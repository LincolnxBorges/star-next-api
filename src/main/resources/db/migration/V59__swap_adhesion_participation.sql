-- Adesão e participação estavam com os significados trocados (CONTEXT.md, seção Preço; plano em
-- docs/plans/2026-10-05-adesao-participacao-correcao-plano.md):
--
--   * o valor FIXO da regra de preço, chamado `participation_quota`, é a ADESÃO;
--   * o percentual da FIPE, chamado `adhesion_rate`/`adesao`, é a PARTICIPAÇÃO (paga no sinistro);
--   * o desconto da operadora incide sobre a adesão fixa — não mais sobre o % da FIPE.
--
-- Só renomeia: nenhum valor é recalculado (decisão D1). Em cotações anteriores a esta migration,
-- `adhesion_fee_discounted` guarda o que foi cobrado pela fórmula antiga (FIPE x taxa x (1 - desconto)),
-- sem relação com `adhesion_fee` — aceito porque não há cliente oficial (D6).

-- pricing_rules: o valor fixo da regra é a adesão.
ALTER TABLE pricing_rules RENAME COLUMN participation_quota TO adhesion_fee;
ALTER TABLE pricing_rules RENAME CONSTRAINT chk_pricing_participation_non_negative
    TO chk_pricing_adhesion_fee_non_negative;

-- tenant_pricing_settings: o % da FIPE é a taxa de participação; o desconto continua sendo da adesão.
ALTER TABLE tenant_pricing_settings RENAME COLUMN adhesion_rate TO participation_rate;
ALTER TABLE tenant_pricing_settings RENAME CONSTRAINT chk_tps_adhesion_rate TO chk_tps_participation_rate;

-- quotations
ALTER TABLE quotations RENAME COLUMN participation_quota TO adhesion_fee;
ALTER TABLE quotations RENAME COLUMN adesao TO participation_amount;
ALTER TABLE quotations RENAME COLUMN adesao_com_desconto TO adhesion_fee_discounted;
ALTER TABLE quotations RENAME COLUMN adhesion_rate TO participation_rate;
-- Regra sem adesão => cotação sem adesão (D5): a adesão com desconto passa a ser nulável.
ALTER TABLE quotations ALTER COLUMN adhesion_fee_discounted DROP NOT NULL;
