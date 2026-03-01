CREATE TABLE pricing_rules (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    category VARCHAR(20) NOT NULL,
    range_min DECIMAL(12,2) NOT NULL,
    range_max DECIMAL(12,2) NOT NULL,
    monthly_fee DECIMAL(10,2) NOT NULL,
    participation_quota DECIMAL(10,2),
    is_active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_pricing_category CHECK (category IN ('NORMAL', 'ESPECIAL', 'UTILITARIO', 'MOTO')),
    CONSTRAINT chk_pricing_range CHECK (range_min < range_max),
    CONSTRAINT chk_pricing_positive CHECK (range_min >= 0 AND monthly_fee >= 0)
);
CREATE INDEX idx_pricing_rules_unit_active ON pricing_rules(unit_id) WHERE is_active = true;
