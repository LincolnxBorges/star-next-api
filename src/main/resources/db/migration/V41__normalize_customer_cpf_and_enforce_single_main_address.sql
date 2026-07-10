-- Higiene de identidade do associado (cluster de P1 da auditoria Fable).

-- 1. Normaliza CPFs existentes para só-dígitos, casando com o CPFValidator (que valida sobre dígitos)
--    e com o índice único idx_customers_tenant_cpf. Normaliza APENAS onde não gera colisão com outro
--    associado ativo do mesmo tenant — duplicatas pré-existentes (mesmo CPF em formatos diferentes)
--    ficam intactas para resolução manual de negócio, em vez de quebrar a migration.
UPDATE customers c
SET cpf = regexp_replace(c.cpf, '\D', '', 'g')
WHERE c.cpf IS NOT NULL
  AND c.deleted_at IS NULL
  AND c.cpf <> regexp_replace(c.cpf, '\D', '', 'g')
  AND NOT EXISTS (
      SELECT 1 FROM customers other
      WHERE other.tenant_id = c.tenant_id
        AND other.id <> c.id
        AND other.deleted_at IS NULL
        AND other.cpf = regexp_replace(c.cpf, '\D', '', 'g')
  );

-- 2. Deduplica endereços principais legados: mantém só o main mais recente por cliente e rebaixa os
--    demais, para que o índice único parcial abaixo possa ser criado.
UPDATE customer_addresses a
SET main = false
WHERE a.main = true
  AND a.id <> (
      SELECT a2.id FROM customer_addresses a2
      WHERE a2.customer_id = a.customer_id AND a2.main = true
      ORDER BY a2.created_at DESC, a2.id DESC
      LIMIT 1
  );

-- 3. Garante no máximo UM endereço principal por cliente (elimina a corrida do check-then-act no
--    updateMainAddress e o 500 em getById/list quando havia >1 main).
CREATE UNIQUE INDEX idx_customer_addresses_one_main
    ON customer_addresses(customer_id) WHERE main;
