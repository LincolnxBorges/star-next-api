-- Create the default tenant owned by the bootstrap admin
INSERT INTO tenants (id, slug, name, owner_id)
VALUES (
    'b0000000-0000-0000-0000-000000000001',
    'star-protecao',
    'Star Proteção',
    'a0000000-0000-0000-0000-000000000001'
);

-- Link the admin user as OWNER of the tenant
INSERT INTO user_tenant_roles (id, user_id, tenant_id, role)
VALUES (
    'c0000000-0000-0000-0000-000000000001',
    'a0000000-0000-0000-0000-000000000001',
    'b0000000-0000-0000-0000-000000000001',
    'OWNER'
);
