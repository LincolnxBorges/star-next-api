CREATE TABLE user_unit_assignments (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id     UUID NOT NULL,
    unit_id     UUID NOT NULL,
    tenant_id   UUID NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    CONSTRAINT fk_uua_user   FOREIGN KEY (user_id)   REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT fk_uua_unit   FOREIGN KEY (unit_id)   REFERENCES units(id) ON DELETE CASCADE,
    CONSTRAINT fk_uua_tenant FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE,
    CONSTRAINT uq_user_unit  UNIQUE (user_id, unit_id)
);

CREATE INDEX idx_uua_user_tenant ON user_unit_assignments(user_id, tenant_id);
CREATE INDEX idx_uua_unit        ON user_unit_assignments(unit_id);
