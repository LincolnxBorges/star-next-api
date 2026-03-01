CREATE TABLE sellers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id UUID NOT NULL REFERENCES users(id),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    cargo VARCHAR(100),
    round_robin_position INTEGER,
    notify_email BOOLEAN NOT NULL DEFAULT true,
    notify_whatsapp BOOLEAN NOT NULL DEFAULT true,
    last_assignment_at TIMESTAMPTZ,
    assignment_count INTEGER NOT NULL DEFAULT 0,
    deactivation_reason TEXT,
    deactivated_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(user_id, tenant_id)
);

CREATE INDEX idx_sellers_tenant_id ON sellers(tenant_id);
CREATE INDEX idx_sellers_tenant_status ON sellers(tenant_id, status);
