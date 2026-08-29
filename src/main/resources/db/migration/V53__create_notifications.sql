-- Notificação como registro de primeira classe. Até aqui o módulo era fire-and-forget: `log.error`
-- e reza. Sem linha no banco não há histórico para o suporte responder "o aviso saiu?", não há
-- retry para falha transitória da Resend/Meta, e nada distingue "não enviamos" de "enviamos e o
-- provedor recusou".
--
-- Uma linha POR CANAL: o mesmo fato de domínio gera até duas notificações independentes, porque
-- elas falham por motivos diferentes (Resend fora do ar / tenant sem template HSM aprovado) e o
-- operador precisa enxergar isso separado.
CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id   UUID NOT NULL REFERENCES units(id)   ON DELETE CASCADE,

    channel VARCHAR(20) NOT NULL,
    type    VARCHAR(40) NOT NULL,
    status  VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',

    -- Destinatário DESNORMALIZADO de propósito: é o endereço/telefone efetivamente usado no envio.
    -- Se o cadastro do associado mudar depois, o histórico precisa continuar dizendo para onde foi.
    recipient      VARCHAR(255) NOT NULL,
    recipient_name VARCHAR(255),

    subject VARCHAR(255),      -- NULL em WHATSAPP
    body    TEXT NOT NULL,     -- texto do WhatsApp / resumo legível do e-mail (é o que o histórico mostra)
    -- Variáveis do template Thymeleaf, serializadas. O HTML NÃO é persistido: re-renderizar no
    -- retry é barato e faz a tentativa seguinte já pegar o branding corrigido do tenant.
    -- TEXT, não JSONB — não há nenhum JSONB no schema hoje.
    payload TEXT,

    -- Referência polimórfica à entidade de origem. Não é FK: uma FK por tipo obrigaria cinco colunas
    -- nuláveis + CHECK garantindo que só uma esteja preenchida, e a notificação é registro histórico
    -- que não deve sumir junto com a origem.
    source_type VARCHAR(30) NOT NULL,
    source_id   UUID NOT NULL,

    attempts        INT NOT NULL DEFAULT 0,
    last_attempt_at TIMESTAMPTZ,
    -- NULL = terminal, não reagendar. Elegibilidade: status='PENDENTE' AND next_attempt_at <= now().
    next_attempt_at TIMESTAMPTZ,
    sent_at         TIMESTAMPTZ,
    error_message   TEXT,
    -- id devolvido pelo provedor (Resend / Meta): chave para o suporte cruzar com o painel deles.
    provider_message_id VARCHAR(255),

    -- Reivindicação do lote pelo job de retry. fly.toml fixa min_machines_running = 2 e não há
    -- ShedLock: as duas máquinas rodam o mesmo @Scheduled. Token + FOR UPDATE SKIP LOCKED evita
    -- entrega dobrada sem trazer dependência nova.
    claim_token UUID,

    -- Idempotência dos gatilhos disparados por JOB (lembrete/vencimento), que releem o mesmo
    -- conjunto todo dia. NULL nos gatilhos por evento, que já são únicos por transição.
    dedupe_key VARCHAR(120),

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- @Version de BaseEntity. Sem ela ddl-auto=validate derruba o boot.
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT chk_notification_channel CHECK (channel IN ('EMAIL','WHATSAPP')),
    CONSTRAINT chk_notification_status  CHECK (status  IN ('PENDENTE','ENVIADO','FALHOU')),
    CONSTRAINT chk_notification_type CHECK (type IN (
        'SINISTRO_STATUS','CONTRACT_STATUS','CONTRACT_WELCOME','QUOTATION_DECISION',
        'SELLER_OPPORTUNITY','LEAD_STATUS_SELLER','PAYMENT_DUE_SOON','PAYMENT_OVERDUE')),
    CONSTRAINT chk_notification_source_type CHECK (source_type IN (
        'QUOTATION','LEAD','CONTRACT','SINISTRO','FINANCIAL_ENTRY'))
);

-- Listagem do painel é sempre escopada por unidade (DataScopeSpecs.inUnit), ordenada por createdAt DESC.
CREATE INDEX idx_notifications_unit_created ON notifications(unit_id, created_at DESC);
CREATE INDEX idx_notifications_unit_status  ON notifications(unit_id, status);
-- Histórico de UM contrato/sinistro/lançamento (aba "notificações" da entidade de origem).
CREATE INDEX idx_notifications_source ON notifications(source_type, source_id);
-- Índice do job de retry. PARCIAL: só as linhas elegíveis entram, mantendo a varredura barata
-- mesmo quando a tabela ficar dominada por ENVIADO.
CREATE INDEX idx_notifications_retry ON notifications(next_attempt_at) WHERE status = 'PENDENTE';
CREATE INDEX idx_notifications_claim ON notifications(claim_token) WHERE claim_token IS NOT NULL;
-- Idempotência dos jobs. Parcial porque a maioria das linhas tem dedupe_key NULL.
CREATE UNIQUE INDEX uq_notifications_dedupe_key ON notifications(dedupe_key) WHERE dedupe_key IS NOT NULL;
