ALTER TABLE units ADD COLUMN whatsapp_phone_number_id VARCHAR(64);
ALTER TABLE units ADD COLUMN whatsapp_enabled BOOLEAN NOT NULL DEFAULT FALSE;

CREATE INDEX idx_units_whatsapp_phone_number_id
    ON units(whatsapp_phone_number_id)
    WHERE whatsapp_phone_number_id IS NOT NULL;
