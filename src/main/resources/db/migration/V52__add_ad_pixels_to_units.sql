-- Pixel de anúncio POR FILIAL, com o tenant como fallback.
--
-- A V49 colocou metaPixelId/gaMeasurementId no tenant, mas a landing é por unidade: com um pixel só
-- por operadora, o custo por lead de cada filial fica indistinguível e o público de remarketing
-- mistura cidades — a rede paga para reimpactar, em Sorocaba, quem visitou a página de Bauru.
--
-- Mesma forma do contato da filial (V51): nuláveis, e quem não preencher herda o da operadora. O
-- fallback é resolvido no SERVIDOR (PublicQuotationService), nunca no front.
ALTER TABLE units ADD COLUMN meta_pixel_id VARCHAR(32);
ALTER TABLE units ADD COLUMN ga_measurement_id VARCHAR(32);
