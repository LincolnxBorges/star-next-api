-- Lead: contato capturado na landing pública quando o veículo NÃO pôde ser cotado.
--
-- Tabela própria, e não Quotation com pricing nulável: em `quotations`, monthly_fee, adesao,
-- adesao_com_desconto e fipe_value são NOT NULL — um lead sem preço não cabe lá. Mexer naquela tabela
-- afetaria contrato, financeiro e dashboard, que a consomem.
--
-- Contato e veículo são DENORMALIZADOS de propósito: lead não qualificado não vira `customers`
-- (find-or-create colapsaria leads distintos num associado só), e os campos do veículo são nuláveis
-- porque só OVER_LIMIT e FIPE_NOT_FOUND chegam com veículo resolvido.
CREATE TABLE leads (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    -- NULL permitido: unidade sem vendedor ativo na fila do round-robin ainda captura o lead.
    seller_id UUID REFERENCES sellers(id),

    customer_name VARCHAR(255) NOT NULL,
    customer_phone VARCHAR(20) NOT NULL,
    customer_email VARCHAR(255),
    cep VARCHAR(9),
    street VARCHAR(255),
    number VARCHAR(20),
    complement VARCHAR(255),
    neighborhood VARCHAR(255),
    city VARCHAR(255),
    state VARCHAR(2),

    plate VARCHAR(8) NOT NULL,
    lookup_error VARCHAR(20) NOT NULL,

    brand VARCHAR(100),
    model VARCHAR(100),
    year VARCHAR(10),
    fipe_value DECIMAL(12,2),
    fipe_code VARCHAR(20),

    status VARCHAR(20) NOT NULL DEFAULT 'NOVO',
    discard_reason VARCHAR(255),

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- @Version de BaseEntity (optimistic locking). Tabela nova já nasce com a coluna; as antigas a
    -- receberam na V38. Sem ela, ddl-auto=validate derruba o boot.
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT chk_lead_status CHECK (status IN ('NOVO', 'EM_CONTATO', 'CONVERTIDO', 'DESCARTADO')),
    -- BLACKLISTED é o único erro com saveAsLead = false: não deve existir lead com esse motivo.
    CONSTRAINT chk_lead_lookup_error CHECK (lookup_error IN ('NOT_FOUND', 'OVER_LIMIT', 'API_ERROR', 'FIPE_NOT_FOUND'))
);

-- Listagem do painel é sempre escopada por unidade (DataScopeSpecs.inUnit), com filtro por status.
CREATE INDEX idx_leads_unit ON leads(unit_id);
CREATE INDEX idx_leads_unit_status ON leads(unit_id, status);
-- SELLER só enxerga os próprios leads (DataScopeSpecs.ownedBySeller).
CREATE INDEX idx_leads_unit_seller ON leads(unit_id, seller_id);
