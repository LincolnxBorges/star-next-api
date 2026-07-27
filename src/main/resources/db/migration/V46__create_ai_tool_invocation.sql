-- Trilha de auditoria própria das invocações de tool do módulo de IA.
-- A auditoria do sistema (audit_logs) só cobre STATUS_CHANGED — leituras da IA não deixariam rastro.
-- O ToolGateway grava UMA linha por invocação, SÍNCRONA, inclusive DENIED/ERROR (fail-closed auditável):
-- "o quê a IA fez, em nome de quem, com que resultado".
CREATE TABLE ai_tool_invocation (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id    UUID NOT NULL REFERENCES tenants(id),
    -- nullable: escopo tenant-wide (OWNER/ADMIN) não tem uma unidade; escopo de sistema (fase proativa) idem.
    unit_id      UUID REFERENCES units(id),
    -- nullable: reservado p/ a fase proativa (AiSystemScope roda por scheduler, sem usuário autenticado).
    user_id      UUID REFERENCES users(id),
    tool_name    VARCHAR(100) NOT NULL,
    outcome      VARCHAR(20)  NOT NULL,   -- SUCCESS | DENIED | ERROR
    scope_kind   VARCHAR(10)  NOT NULL,   -- UNIT | TENANT
    role         VARCHAR(30),             -- papel do solicitante (null em ações de sistema)
    duration_ms  BIGINT,
    message      VARCHAR(500),            -- motivo da recusa / erro (sem PII nem detalhe interno)
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_ai_tool_invocation_tenant_created ON ai_tool_invocation(tenant_id, created_at);
CREATE INDEX idx_ai_tool_invocation_tool ON ai_tool_invocation(tool_name);
