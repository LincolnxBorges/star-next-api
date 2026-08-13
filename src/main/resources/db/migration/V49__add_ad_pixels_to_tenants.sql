-- Pixel de anúncio da landing pública, um por cliente: cada operadora roda o próprio anúncio e mede a
-- própria conversão. É config, não conteúdo — a landing continua se montando do cadastro existente,
-- sem campo de conteúdo por cliente.
--
-- ⚠️ Consequência que anda junto: pixel de terceiro grava cookie, então o consentimento LGPD deixa de
-- ser item em aberto e vira requisito de lançamento (banner bloqueando o disparo até o aceite).
ALTER TABLE tenants ADD COLUMN meta_pixel_id VARCHAR(32);
ALTER TABLE tenants ADD COLUMN ga_measurement_id VARCHAR(32);
