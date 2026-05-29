CREATE TABLE whatsapp_flow_sessions (
    id             UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    unit_id        UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    tenant_id      UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    customer_phone VARCHAR(20) NOT NULL,
    flow_token     VARCHAR(255) NOT NULL,
    status         VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    quotation_id   UUID REFERENCES quotations(id),
    expires_at     TIMESTAMPTZ NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_flow_session_status CHECK (status IN ('PENDING', 'COMPLETED', 'EXPIRED')),
    CONSTRAINT uq_flow_session_token UNIQUE (flow_token)
);

CREATE INDEX idx_flow_sessions_phone_unit
    ON whatsapp_flow_sessions(customer_phone, unit_id);

CREATE INDEX idx_flow_sessions_flow_token
    ON whatsapp_flow_sessions(flow_token);

CREATE INDEX idx_flow_sessions_pending_expires
    ON whatsapp_flow_sessions(status, expires_at)
    WHERE status = 'PENDING';
