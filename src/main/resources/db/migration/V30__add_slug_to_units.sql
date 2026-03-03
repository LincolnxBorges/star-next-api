-- Add slug column to units table
ALTER TABLE units ADD COLUMN slug VARCHAR(255);

-- Populate slug for existing units (derived from name: lowercase, no accents, spaces to hyphens)
UPDATE units SET slug = LOWER(
    REGEXP_REPLACE(
        REGEXP_REPLACE(
            TRANSLATE(name,
                'ÁÀÂÃÄáàâãäÉÈÊËéèêëÍÌÎÏíìîïÓÒÔÕÖóòôõöÚÙÛÜúùûüÇçÑñ',
                'AAAAAaaaaaEEEEeeeeIIIIiiiiOOOOOoooooUUUUuuuuCcNn'),
            '[^a-zA-Z0-9\s-]', '', 'g'),
        '\s+', '-', 'g')
);

-- Make slug NOT NULL after populating
ALTER TABLE units ALTER COLUMN slug SET NOT NULL;

-- Unique index: slug must be unique per tenant
CREATE UNIQUE INDEX uq_units_slug_tenant ON units(tenant_id, slug);
