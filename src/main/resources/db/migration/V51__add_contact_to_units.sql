-- Telefone e e-mail POR FILIAL.
--
-- A landing é por unidade, mas `units` só tinha slug/name/address/city/state — o contato exibido caía
-- no do tenant, que numa rede regional é a matriz. Resultado: o visitante de Sorocaba vê o telefone de
-- São Paulo na página em que ele decide se liga ou não.
--
-- Nuláveis de propósito: quem não preencher mantém o fallback para o contato do tenant, então a coluna
-- entra sem exigir migração de dado nem quebrar as unidades já cadastradas.
ALTER TABLE units ADD COLUMN phone VARCHAR(20);
ALTER TABLE units ADD COLUMN email VARCHAR(255);
