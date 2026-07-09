CREATE TABLE financial_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    contract_id UUID REFERENCES contracts(id),
    type VARCHAR(30) NOT NULL,
    direction VARCHAR(10) NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',
    amount DECIMAL(12,2) NOT NULL,
    due_date TIMESTAMPTZ NOT NULL,
    paid_at TIMESTAMPTZ,
    description TEXT,
    cancellation_reason VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_financial_entry_type CHECK (type IN ('MENSALIDADE', 'ADESAO', 'COMISSAO', 'SINISTRO_PAGO', 'OUTRA_RECEITA', 'OUTRA_DESPESA')),
    CONSTRAINT chk_financial_entry_direction CHECK (direction IN ('RECEITA', 'DESPESA')),
    CONSTRAINT chk_financial_entry_status CHECK (status IN ('PENDENTE', 'PAGO', 'CANCELADO', 'VENCIDO'))
);

CREATE INDEX idx_financial_entries_unit ON financial_entries(unit_id);
CREATE INDEX idx_financial_entries_contract ON financial_entries(contract_id);
CREATE INDEX idx_financial_entries_status ON financial_entries(unit_id, status);
CREATE INDEX idx_financial_entries_due_date ON financial_entries(unit_id, due_date);
