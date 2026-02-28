-- Bootstrap admin user. Password: Star@2026! (bcrypt hashed)
INSERT INTO users (id, email, password_hash, full_name, active, email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'admin@starprotecao.com.br',
    '$2b$12$dfSyZgiAwzIE4dhsjnf/XeuO2BXevVVVVE4rwZyvL0qyfZp0q22DO',
    'Star Protecao Admin',
    true,
    true
);
