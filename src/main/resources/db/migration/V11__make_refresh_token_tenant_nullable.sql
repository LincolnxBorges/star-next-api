ALTER TABLE refresh_tokens ALTER COLUMN tenant_id DROP NOT NULL;

ALTER TABLE refresh_tokens DROP CONSTRAINT fk_rt_tenant;
ALTER TABLE refresh_tokens ADD CONSTRAINT fk_rt_tenant
    FOREIGN KEY (tenant_id) REFERENCES tenants(id) ON DELETE CASCADE;
