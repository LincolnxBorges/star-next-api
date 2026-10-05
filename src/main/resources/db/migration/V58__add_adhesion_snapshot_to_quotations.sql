-- Snapshot das taxas usadas no cálculo da adesão de cada cotação. Com a taxa por tenant (V57), duas
-- cotações do mesmo FIPE podem ter adesões diferentes; sem o snapshot ninguém explicaria por quê.
--
-- Nuláveis: cotações anteriores a esta migration não registraram a taxa. NÃO preencher com 2/20 —
-- seria afirmar uma taxa que ninguém gravou.
ALTER TABLE quotations
    ADD COLUMN adhesion_rate NUMERIC(5,2),
    ADD COLUMN adhesion_discount NUMERIC(5,2);
