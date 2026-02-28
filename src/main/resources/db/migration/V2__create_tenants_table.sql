CREATE TABLE tenants (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    slug          VARCHAR(100) UNIQUE NOT NULL,
    name          VARCHAR(255) NOT NULL,
    logo_url      VARCHAR(512),
    primary_color VARCHAR(7),
    owner_id      UUID NOT NULL,
    active        BOOLEAN NOT NULL DEFAULT true,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now()
);

CREATE INDEX idx_tenants_slug  ON tenants(slug);
CREATE INDEX idx_tenants_owner ON tenants(owner_id);

ALTER TABLE tenants
    ADD CONSTRAINT fk_tenants_owner
    FOREIGN KEY (owner_id) REFERENCES users(id);
