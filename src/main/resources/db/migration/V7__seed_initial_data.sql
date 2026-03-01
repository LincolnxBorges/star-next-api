-- Bootstrap admin user. Password: Star@2026! (bcrypt hashed)
INSERT INTO users (id, email, password_hash, full_name, active, email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'admin@starprotecao.com.br',
    '$2a$10$wK63zXQTGQGwruGhfEtseuy8fLPCl2dCtDQtOex67mc/jDSo3Ylo6',
    'Star Protecao Admin',
    true,
    true
);
