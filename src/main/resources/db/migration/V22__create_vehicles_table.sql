CREATE TABLE vehicles (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    plate VARCHAR(8) NOT NULL,
    brand VARCHAR(100) NOT NULL,
    model VARCHAR(100) NOT NULL,
    year VARCHAR(10) NOT NULL,
    fipe_value DECIMAL(12,2) NOT NULL,
    fipe_code VARCHAR(20) NOT NULL,
    fuel VARCHAR(50),
    color VARCHAR(50),
    category VARCHAR(20) NOT NULL,
    usage_type VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_vehicle_category CHECK (category IN ('NORMAL', 'ESPECIAL', 'UTILITARIO', 'MOTO')),
    CONSTRAINT chk_vehicle_usage CHECK (usage_type IN ('PARTICULAR', 'COMERCIAL'))
);
CREATE INDEX idx_vehicles_unit ON vehicles(unit_id);
CREATE INDEX idx_vehicles_plate ON vehicles(unit_id, plate);
