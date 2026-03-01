CREATE TABLE round_robin_configs (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL UNIQUE REFERENCES tenants(id) ON DELETE CASCADE,
    method VARCHAR(20) NOT NULL DEFAULT 'SEQUENTIAL',
    pending_lead_limit INTEGER,
    skip_overloaded BOOLEAN NOT NULL DEFAULT true,
    notify_when_all_overloaded BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
