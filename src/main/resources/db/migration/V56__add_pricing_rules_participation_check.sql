-- A participação é opcional, mas negativa nunca: o create da API não validava (o update sim) e o
-- chk_pricing_positive da V21 só cobria range_min e monthly_fee.
ALTER TABLE pricing_rules
    ADD CONSTRAINT chk_pricing_participation_non_negative
    CHECK (participation_quota IS NULL OR participation_quota >= 0);
