package br.com.starprotecaoai.starprotecaoapi.notification.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Uma tentativa de avisar alguém — persistida.
 *
 * <p>Até aqui o módulo era fire-and-forget: {@code log.error} e reza. Sem linha no banco não havia
 * histórico para o suporte responder "o aviso saiu?", não havia retry para falha transitória da
 * Resend/Meta, e nada distinguia "não enviamos" de "enviamos e o provedor recusou".
 *
 * <p><b>Uma linha por canal.</b> Um mesmo fato de domínio (sinistro aprovado) vira até duas
 * notificações independentes — EMAIL e WHATSAPP —, porque elas falham por motivos diferentes e o
 * operador precisa ver isso separado.
 *
 * <p>⚠️ <b>Só o {@code NotificationOutbox} escreve nesta entidade.</b> Backoff, contagem de tentativas
 * e transições de status estão todos lá; espalhar isso por services faz o invariante da tabela de
 * estados ({@link NotificationStatus}) deixar de valer.
 *
 * <p>{@code tenant} e {@code unit} são {@code @ManyToOne}, e não UUID solto como em {@code AuditLog}:
 * é o que faz {@code DataScopeSpecs.inUnit(unitId)} funcionar verbatim no endpoint de histórico.
 */
@Entity
@Table(name = "notifications")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Notification extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private NotificationChannel channel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private NotificationType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private NotificationStatus status = NotificationStatus.PENDENTE;

    /**
     * Endereço/telefone efetivamente usado no envio — <b>desnormalizado de propósito</b>. Se o cadastro
     * do associado mudar depois, o histórico precisa continuar dizendo para onde a mensagem foi.
     */
    @Column(nullable = false)
    private String recipient;

    @Column(name = "recipient_name")
    private String recipientName;

    /** {@code null} em WHATSAPP — a Meta não tem assunto. */
    private String subject;

    /** Texto do WhatsApp / resumo legível do e-mail. É o que a tela de histórico mostra. */
    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    /**
     * Variáveis do template Thymeleaf, serializadas em JSON por Jackson.
     *
     * <p>O HTML renderizado <b>não</b> é persistido: re-renderizar no retry é barato e faz a tentativa
     * seguinte já pegar o branding corrigido do tenant. {@code TEXT} e não {@code jsonb} porque não há
     * uma única coluna {@code jsonb} no schema hoje — não vale introduzir o mapeamento por isto.
     */
    @Column(columnDefinition = "TEXT")
    private String payload;

    @Enumerated(EnumType.STRING)
    @Column(name = "source_type", nullable = false, length = 30)
    private NotificationSourceType sourceType;

    @Column(name = "source_id", nullable = false)
    private UUID sourceId;

    @Column(nullable = false)
    @Builder.Default
    private Integer attempts = 0;

    @Column(name = "last_attempt_at")
    private OffsetDateTime lastAttemptAt;

    /** {@code null} = terminal, não reagendar. Elegibilidade: {@code PENDENTE} e {@code <= now()}. */
    @Column(name = "next_attempt_at")
    private OffsetDateTime nextAttemptAt;

    @Column(name = "sent_at")
    private OffsetDateTime sentAt;

    @Column(name = "error_message", columnDefinition = "TEXT")
    private String errorMessage;

    /** Id devolvido pelo provedor (Resend / Meta): chave para o suporte cruzar com o painel deles. */
    @Column(name = "provider_message_id")
    private String providerMessageId;

    /**
     * Reivindicação do lote pelo job de retry. {@code fly.toml} fixa {@code min_machines_running = 2}
     * e não há ShedLock: as duas máquinas rodam o mesmo {@code @Scheduled}. Token + {@code FOR UPDATE
     * SKIP LOCKED} evita entrega dobrada sem trazer dependência nova.
     */
    @Column(name = "claim_token")
    private UUID claimToken;

    /**
     * Idempotência dos gatilhos disparados por <b>job</b> (lembrete/vencimento), que releem o mesmo
     * conjunto todo dia. {@code null} nos gatilhos por evento, que já são únicos por transição — daí o
     * índice único ser parcial.
     */
    @Column(name = "dedupe_key", length = 120)
    private String dedupeKey;
}
