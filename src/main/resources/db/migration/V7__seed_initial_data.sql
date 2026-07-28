-- Bootstrap admin: linha-âncora do platform admin, criada SEM credencial utilizável.
--
-- O password_hash abaixo NÃO é um hash BCrypt válido — nenhuma senha casa com ele
-- (BCryptPasswordEncoder.matches() retorna false para qualquer entrada) — e a conta
-- nasce inativa. Isso garante que nenhum ambiente, em especial produção, suba com uma
-- credencial conhecida por quem tem acesso ao repositório.
--
-- Para provisionar o acesso real, defina BOOTSTRAP_ADMIN_EMAIL e BOOTSTRAP_ADMIN_PASSWORD
-- (em produção: `fly secrets set ...`). O BootstrapAdminRunner assume esta mesma linha no
-- boot, aplica o hash BCrypt da senha informada e ativa a conta. Sem essas variáveis, a
-- conta permanece inutilizável.
--
-- O id é fixo porque V9 (papel OWNER) e V10 (flag platform_admin) referenciam esta linha.
INSERT INTO users (id, email, password_hash, full_name, active, email_verified)
VALUES (
    'a0000000-0000-0000-0000-000000000001',
    'bootstrap@invalid.local',
    'DISABLED-no-credential-provisioned-see-BootstrapAdminRunner',
    'Bootstrap Admin',
    false,
    false
);
