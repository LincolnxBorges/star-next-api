-- Elimina a corrida de duas mensagens quase simultâneas do mesmo cliente criando dois Flows/sessões:
-- no máximo UMA sessão PENDING por (customer_phone, unit_id).

-- Antes do índice, expira PENDING duplicados existentes (mantém o mais recente por telefone+unidade),
-- senão a criação do índice único falharia sobre dados legados.
UPDATE whatsapp_flow_sessions s SET status = 'EXPIRED'
WHERE s.status = 'PENDING' AND EXISTS (
    SELECT 1 FROM whatsapp_flow_sessions s2
    WHERE s2.customer_phone = s.customer_phone
      AND s2.unit_id = s.unit_id
      AND s2.status = 'PENDING'
      AND s2.created_at > s.created_at
);

CREATE UNIQUE INDEX uq_flow_session_pending_per_phone_unit
    ON whatsapp_flow_sessions (customer_phone, unit_id)
    WHERE status = 'PENDING';
