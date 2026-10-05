-- Taxa de adesão e desconto da adesão POR TENANT (até aqui, constantes em PricingDefaults: 2% e 20%).
--
-- Linha OPCIONAL: tenant sem linha continua nos defaults do código. Por isso não há backfill nem passo
-- novo no onboarding — nenhuma operadora muda de preço com este deploy.
--
-- Tabela própria, e não colunas em `tenants`: preço é outro assunto que branding/WhatsApp, e os limites
-- FIPE por categoria (hoje fixos em VehicleLookupService) são candidatos naturais a morar aqui.
CREATE TABLE tenant_pricing_settings (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    -- Percentuais: adesão = FIPE x adhesion_rate / 100; com desconto = adesão x (1 - adhesion_discount / 100).
    -- Desconto 100% é permitido (adesão R$ 0,00) — decisão de produto do plano de 2026-10-05.
    adhesion_rate NUMERIC(5,2) NOT NULL,
    adhesion_discount NUMERIC(5,2) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- @Version de BaseEntity. Sem ela ddl-auto=validate derruba o boot.
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_tenant_pricing_settings_tenant UNIQUE (tenant_id),
    CONSTRAINT chk_tps_adhesion_rate CHECK (adhesion_rate BETWEEN 0 AND 100),
    CONSTRAINT chk_tps_adhesion_discount CHECK (adhesion_discount BETWEEN 0 AND 100)
);
