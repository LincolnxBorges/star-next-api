CREATE TABLE customers (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    email VARCHAR(255) NOT NULL,
    phone VARCHAR(20) NOT NULL,
    cpf VARCHAR(14),
    deleted_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX idx_customers_tenant_email
    ON customers(tenant_id, lower(email)) WHERE deleted_at IS NULL;
CREATE UNIQUE INDEX idx_customers_tenant_cpf
    ON customers(tenant_id, cpf) WHERE deleted_at IS NULL AND cpf IS NOT NULL;
CREATE INDEX idx_customers_tenant_id
    ON customers(tenant_id) WHERE deleted_at IS NULL;
