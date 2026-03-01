CREATE TABLE blacklist_entries (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    brand VARCHAR(100) NOT NULL,
    model VARCHAR(100),
    reason VARCHAR(255) NOT NULL DEFAULT 'Nao trabalhamos com este veiculo',
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_blacklist_tenant_active ON blacklist_entries(tenant_id) WHERE is_active = true;
CREATE INDEX idx_blacklist_unit_active ON blacklist_entries(unit_id) WHERE is_active = true;
