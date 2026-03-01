CREATE TABLE sinistros (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    contract_id UUID NOT NULL REFERENCES contracts(id),
    customer_id UUID NOT NULL REFERENCES customers(id),
    vehicle_id UUID NOT NULL REFERENCES vehicles(id),
    claim_number VARCHAR(20) NOT NULL,
    type VARCHAR(30) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ABERTO',
    description TEXT NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    police_report_number VARCHAR(50),
    estimated_amount DECIMAL(12,2),
    approved_amount DECIMAL(12,2),
    denial_reason VARCHAR(500),
    paid_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_sinistro_status CHECK (status IN ('ABERTO', 'EM_ANALISE', 'APROVADO', 'NEGADO', 'PAGO')),
    CONSTRAINT chk_sinistro_type CHECK (type IN ('ROUBO', 'FURTO', 'COLISAO', 'PERDA_TOTAL', 'INCENDIO', 'ALAGAMENTO', 'OUTROS')),
    CONSTRAINT uq_claim_number_tenant UNIQUE (tenant_id, claim_number)
);

CREATE INDEX idx_sinistros_unit ON sinistros(unit_id);
CREATE INDEX idx_sinistros_contract ON sinistros(contract_id);
CREATE INDEX idx_sinistros_customer ON sinistros(customer_id);
CREATE INDEX idx_sinistros_status ON sinistros(unit_id, status);
CREATE INDEX idx_sinistros_number ON sinistros(tenant_id, claim_number);
