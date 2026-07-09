-- Contador atômico por (tenant, escopo, ano) para gerar contract_number / claim_number sem race.
-- Substitui o MAX+1 (read-then-write) por um upsert INSERT ... ON CONFLICT DO UPDATE ... RETURNING.
CREATE TABLE number_sequence (
    tenant_id UUID    NOT NULL,
    scope     VARCHAR(20) NOT NULL,   -- 'CONTRACT' | 'CLAIM'
    year      INTEGER NOT NULL,
    counter   BIGINT  NOT NULL,
    PRIMARY KEY (tenant_id, scope, year)
);

-- Seed a partir dos números já existentes, para o próximo valor continuar de MAX+1
-- (evita colidir com uq_contract_number_tenant / uq_claim_number_tenant).
-- contract_number = 'YYYY-NNNN' -> ano = posições 1..4, sequência = a partir da posição 6.
INSERT INTO number_sequence (tenant_id, scope, year, counter)
SELECT tenant_id,
       'CONTRACT',
       CAST(SUBSTRING(contract_number FROM 1 FOR 4) AS integer),
       MAX(CAST(SUBSTRING(contract_number FROM 6) AS integer))
FROM contracts
GROUP BY tenant_id, CAST(SUBSTRING(contract_number FROM 1 FOR 4) AS integer);

-- claim_number = 'SIN-YYYY-NNNN' -> ano = posições 5..8, sequência = a partir da posição 10.
INSERT INTO number_sequence (tenant_id, scope, year, counter)
SELECT tenant_id,
       'CLAIM',
       CAST(SUBSTRING(claim_number FROM 5 FOR 4) AS integer),
       MAX(CAST(SUBSTRING(claim_number FROM 10) AS integer))
FROM sinistros
GROUP BY tenant_id, CAST(SUBSTRING(claim_number FROM 5 FOR 4) AS integer);
