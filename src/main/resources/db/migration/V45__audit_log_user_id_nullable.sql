-- Ações de sistema (jobs @Scheduled, fluxo WhatsApp) auditam sem usuário autenticado (userName='SYSTEM').
-- Com user_id NOT NULL, o insert de auditoria falhava e revertia a própria transição de status de negócio.
-- A FK para users(id) é mantida (uma FK nullable não valida linhas com NULL).
ALTER TABLE audit_logs ALTER COLUMN user_id DROP NOT NULL;
