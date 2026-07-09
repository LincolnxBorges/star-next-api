-- whatsapp_app_secret passa a guardar o valor cifrado (AES-256-GCM + base64 + prefixo 'enc:'),
-- que é mais longo que o segredo original. Alarga de VARCHAR(255) para TEXT.
-- (whatsapp_access_token já é TEXT.)
ALTER TABLE tenants ALTER COLUMN whatsapp_app_secret TYPE TEXT;
