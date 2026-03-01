-- Seller N:N with Units
CREATE TABLE seller_unit_assignments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    seller_id UUID NOT NULL REFERENCES sellers(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    round_robin_position INTEGER,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE(seller_id, unit_id)
);
CREATE INDEX idx_seller_units_seller ON seller_unit_assignments(seller_id);
CREATE INDEX idx_seller_units_unit ON seller_unit_assignments(unit_id);

-- Migrate existing sellers to default unit with their current round-robin positions
INSERT INTO seller_unit_assignments (seller_id, unit_id, round_robin_position)
SELECT s.id, (SELECT u.id FROM units u WHERE u.tenant_id = s.tenant_id LIMIT 1), s.round_robin_position
FROM sellers s;

-- Remove round_robin_position from sellers table
ALTER TABLE sellers DROP COLUMN round_robin_position;

-- Round-robin config changes from tenant-scoped to unit-scoped
ALTER TABLE round_robin_configs ADD COLUMN unit_id UUID REFERENCES units(id);
UPDATE round_robin_configs SET unit_id = (SELECT u.id FROM units u WHERE u.tenant_id = round_robin_configs.tenant_id LIMIT 1);
ALTER TABLE round_robin_configs ALTER COLUMN unit_id SET NOT NULL;
ALTER TABLE round_robin_configs DROP CONSTRAINT round_robin_configs_tenant_id_key;
ALTER TABLE round_robin_configs ADD CONSTRAINT round_robin_configs_unit_id_key UNIQUE(unit_id);
