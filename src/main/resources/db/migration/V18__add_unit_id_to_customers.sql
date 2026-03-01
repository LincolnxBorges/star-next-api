-- Create default unit for the seed tenant
INSERT INTO units (id, tenant_id, name, active)
VALUES ('d0000000-0000-0000-0000-000000000001', 'b0000000-0000-0000-0000-000000000001', 'Matriz', true)
ON CONFLICT DO NOTHING;

-- Add unit_id to customers
ALTER TABLE customers ADD COLUMN unit_id UUID REFERENCES units(id);
UPDATE customers SET unit_id = (SELECT u.id FROM units u WHERE u.tenant_id = customers.tenant_id LIMIT 1);
ALTER TABLE customers ALTER COLUMN unit_id SET NOT NULL;
CREATE INDEX idx_customers_unit_id ON customers(unit_id);
