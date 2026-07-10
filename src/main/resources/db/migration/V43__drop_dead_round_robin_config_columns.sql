-- Config morta: 'method' (LOAD_BALANCE/PERFORMANCE/SPEED nunca implementados) e
-- 'notify_when_all_overloaded' (nunca consultado) eram persistidos mas jamais aplicados.
-- Removidos para a API não mentir; só o rodízio (posição) + skip_overloaded/pending_lead_limit valem.
ALTER TABLE round_robin_configs DROP COLUMN IF EXISTS method;
ALTER TABLE round_robin_configs DROP COLUMN IF EXISTS notify_when_all_overloaded;
