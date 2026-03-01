CREATE TABLE quotations (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    customer_id UUID NOT NULL REFERENCES customers(id),
    vehicle_id UUID NOT NULL REFERENCES vehicles(id),
    seller_id UUID NOT NULL REFERENCES sellers(id),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    monthly_fee DECIMAL(10,2) NOT NULL,
    participation_quota DECIMAL(10,2),
    adesao DECIMAL(10,2) NOT NULL,
    adesao_com_desconto DECIMAL(10,2) NOT NULL,
    fipe_value DECIMAL(12,2) NOT NULL,
    notes TEXT,
    rejection_reason VARCHAR(255),
    expires_at TIMESTAMPTZ NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_quotation_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXPIRED', 'CONVERTED'))
);

CREATE INDEX idx_quotations_unit ON quotations(unit_id);
CREATE INDEX idx_quotations_customer ON quotations(customer_id);
CREATE INDEX idx_quotations_seller ON quotations(seller_id);
CREATE INDEX idx_quotations_status ON quotations(unit_id, status);
