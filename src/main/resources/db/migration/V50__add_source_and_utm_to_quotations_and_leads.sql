-- Origem + parâmetros de campanha na cotação e no lead.
--
-- Isto é OBSERVABILIDADE, não analytics de marketing. Com 50 landings no ar, uma que PARA de converter
-- é invisível sem origem gravada: um funil que zera é o alerta de que o certificado de alguém expirou,
-- de que o DNS caiu, ou de que a unidade ficou sem regra de preço. Hoje lead de landing, cotação do
-- WhatsApp Flows e cotação digitada pelo vendedor são indistinguíveis na tabela.
--
-- DEFAULT 'MANUAL' é o backfill: as linhas que já existem foram digitadas por um humano no painel —
-- é a descrição verdadeira delas, não um placeholder. Sem o DEFAULT, o ADD COLUMN NOT NULL falharia
-- numa tabela com dados.

ALTER TABLE quotations ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE quotations ADD COLUMN utm_source VARCHAR(100);
ALTER TABLE quotations ADD COLUMN utm_medium VARCHAR(100);
ALTER TABLE quotations ADD COLUMN utm_campaign VARCHAR(100);
ALTER TABLE quotations ADD COLUMN utm_content VARCHAR(100);
ALTER TABLE quotations ADD COLUMN utm_term VARCHAR(100);

ALTER TABLE quotations ADD CONSTRAINT chk_quotations_source
    CHECK (source IN ('LANDING_PUBLICA', 'WHATSAPP_FLOW', 'MANUAL'));

-- `leads` nasceu na V48 e não tem linha em produção, mas recebe o mesmo tratamento: o default é o que
-- mantém a coluna NOT NULL sem exigir que todo INSERT informe a origem.
ALTER TABLE leads ADD COLUMN source VARCHAR(20) NOT NULL DEFAULT 'MANUAL';
ALTER TABLE leads ADD COLUMN utm_source VARCHAR(100);
ALTER TABLE leads ADD COLUMN utm_medium VARCHAR(100);
ALTER TABLE leads ADD COLUMN utm_campaign VARCHAR(100);
ALTER TABLE leads ADD COLUMN utm_content VARCHAR(100);
ALTER TABLE leads ADD COLUMN utm_term VARCHAR(100);

ALTER TABLE leads ADD CONSTRAINT chk_leads_source
    CHECK (source IN ('LANDING_PUBLICA', 'WHATSAPP_FLOW', 'MANUAL'));

-- A pergunta que este campo existe para responder é "como está o funil DESTA unidade, por origem, ao
-- longo do tempo" — daí o índice composto com created_at, e não um índice só em source (que teria
-- cardinalidade 3 e não serviria para nada).
CREATE INDEX idx_quotations_unit_source_created ON quotations(unit_id, source, created_at);
CREATE INDEX idx_leads_unit_source_created ON leads(unit_id, source, created_at);
