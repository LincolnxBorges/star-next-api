package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerNotificationPreferences;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.ContractMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.FinancialMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.NotificationContent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.QuotationMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.SellerMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.SinistroMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A <b>intenção de negócio</b>: traduz um fato de domínio em uma ou duas notificações.
 *
 * <p>Era um god-service — redigia o texto, escolhia o canal, chamava a Resend e engolia o erro. A v2
 * quebrou isso em quatro: a redação foi para {@code application/message/*Messages}, o estado para o
 * {@link NotificationOutbox}, o I/O para o {@link NotificationDispatcher} e o reagendamento para o
 * {@code NotificationRetryJob} — que esta classe sequer importa.
 *
 * <p>O que sobrou aqui é só isto: <b>quem</b> deve ser avisado de <b>quê</b>, e por quais canais.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationOutbox outbox;
    private final NotificationDispatcher dispatcher;
    private final NotificationContextResolver contextResolver;
    private final CustomerRepository customerRepository;

    /**
     * Recebe o <b>evento</b>, e não os campos soltos, de propósito: o e-mail de sinistro mostra
     * protocolo, tipo, data, veículo e valores, e a assinatura equivalente teria quinze parâmetros
     * posicionais — trocar dois {@code String} por engano mandaria o dado errado ao associado, em
     * silêncio e sem erro de compilação. O acoplamento ao record do domínio já existe: os listeners
     * deste módulo importam esses eventos.
     */
    public void notifySinistroStatusChange(SinistroStatusChangedEvent event) {
        NotificationContent content = SinistroMessages.statusChange(
                event.customerName(), event.claimNumber(), event.newStatus(), event.type(),
                event.occurredAt(), event.vehicleDescription(), event.vehiclePlate(),
                event.estimatedAmount(), event.approvedAmount(), event.denialReason());
        enqueueBoth(event.tenantId(), event.unitId(), NotificationType.SINISTRO_STATUS,
                NotificationSourceType.SINISTRO, event.sinistroId(), event.customerId(),
                event.customerName(), event.customerEmail(), event.customerPhone(), content, null);
    }

    public void notifyContractStatusChange(UUID tenantId, UUID unitId, UUID contractId, UUID customerId,
                                           String customerName, String customerEmail, String customerPhone,
                                           String contractNumber, ContractStatus newStatus) {
        NotificationContent content = ContractMessages.statusChange(customerName, contractNumber, newStatus);
        enqueueBoth(tenantId, unitId, NotificationType.CONTRACT_STATUS,
                NotificationSourceType.CONTRACT, contractId, customerId,
                customerName, customerEmail, customerPhone, content, null);
    }

    /**
     * Cotação aprovada ou rejeitada — o momento em que o associado está esperando resposta.
     *
     * <p>Recebe o evento pelo mesmo motivo de {@link #notifySinistroStatusChange}: o e-mail mostra a
     * proposta inteira (adesão, mensalidade, participação, validade e consultor).
     */
    public void notifyQuotationDecision(QuotationStatusChangedEvent event) {
        NotificationContent content = QuotationMessages.decision(
                event.customerName(), event.vehiclePlate(), event.vehicleDescription(), event.newStatus(),
                event.monthlyFee(), event.adhesionFeeDiscounted(), event.participationAmount(),
                event.participationRate(),
                event.expiresAt(), event.sellerName());
        enqueueBoth(event.tenantId(), event.unitId(), NotificationType.QUOTATION_DECISION,
                NotificationSourceType.QUOTATION, event.quotationId(), event.customerId(),
                event.customerName(), event.customerEmail(), event.customerPhone(), content, null);
    }

    /**
     * Boas-vindas na criação do contrato.
     *
     * <p>Não se confunde com {@link #notifyContractStatusChange}: o contrato nasce {@code ACTIVE} sem
     * passar por {@code updateStatus}, então aquele gatilho nunca dispara na criação.
     */
    public void notifyContractWelcome(ContractCreatedEvent event) {
        NotificationContent content = ContractMessages.welcome(
                event.customerName(), event.contractNumber(), event.vehiclePlate(),
                event.monthlyFee(), event.startedAt());
        enqueueBoth(event.tenantId(), event.unitId(), NotificationType.CONTRACT_WELCOME,
                NotificationSourceType.CONTRACT, event.contractId(), event.customerId(),
                event.customerName(), event.customerEmail(), event.customerPhone(), content, null);
    }

    /**
     * Mudança de status de um lead, endereçada ao vendedor dono dele.
     *
     * <p>Destinatário interno: as preferências {@code notifyEmail}/{@code notifyWhatsapp} do
     * {@code Seller} mandam, como em {@link #notifySellerOfNewOpportunity}.
     */
    public void notifyLeadStatusChange(UUID tenantId, UUID unitId, UUID leadId, SellerContact seller,
                                       String customerName, String plate,
                                       LeadStatus oldStatus, LeadStatus newStatus) {
        NotificationContent content = SellerMessages.leadStatusChange(
                seller.name(), customerName, plate, oldStatus, newStatus);

        if (seller.notifyEmail()) {
            enqueue(tenantId, unitId, NotificationChannel.EMAIL, NotificationType.LEAD_STATUS_SELLER,
                    NotificationSourceType.LEAD, leadId, seller.email(), seller.name(), content, null);
        }
        if (seller.notifyWhatsapp() && whatsAppConfigured(unitId)) {
            enqueue(tenantId, unitId, NotificationChannel.WHATSAPP, NotificationType.LEAD_STATUS_SELLER,
                    NotificationSourceType.LEAD, leadId, seller.phone(), seller.name(), content, null);
        }
    }

    /**
     * Lembrete de mensalidade a vencer.
     *
     * <p>A {@code dedupeKey} é o que torna este gatilho seguro: o job relê o mesmo conjunto todo dia e
     * as duas máquinas da Fly rodam às 04:00 juntas. Com a chave, o índice único parcial deixa passar
     * exatamente uma linha por lançamento — e a reexecução manual do job também fica inofensiva.
     */
    public void notifyPaymentDueSoon(BillingNotificationTarget target) {
        NotificationContent content = FinancialMessages.dueSoon(
                target.customerName(), target.contractNumber(), target.amount(), target.dueDate());
        enqueueBoth(target.tenantId(), target.unitId(), NotificationType.PAYMENT_DUE_SOON,
                NotificationSourceType.FINANCIAL_ENTRY, target.entryId(), target.customerId(),
                target.customerName(), target.customerEmail(), target.customerPhone(),
                content, "FIN_DUE_SOON:" + target.entryId());
    }

    /** Aviso de mensalidade vencida. Mesma mecânica de idempotência do lembrete. */
    public void notifyPaymentOverdue(BillingNotificationTarget target) {
        NotificationContent content = FinancialMessages.overdue(
                target.customerName(), target.contractNumber(), target.amount(), target.dueDate());
        enqueueBoth(target.tenantId(), target.unitId(), NotificationType.PAYMENT_OVERDUE,
                NotificationSourceType.FINANCIAL_ENTRY, target.entryId(), target.customerId(),
                target.customerName(), target.customerEmail(), target.customerPhone(),
                content, "FIN_OVERDUE:" + target.entryId());
    }

    /**
     * Avisa o <b>vendedor</b> que o round-robin acabou de lhe entregar uma oportunidade.
     *
     * <p>Diferente dos dois métodos acima, o destinatário aqui é interno — e por isso as preferências
     * dele mandam: {@code notifyEmail} e {@code notifyWhatsapp} existem na entidade {@code Seller} e
     * um canal desligado é decisão do vendedor, não defeito a contornar. Contato faltando apenas pula
     * aquele canal.
     */
    public void notifySellerOfNewOpportunity(UUID tenantId, UUID unitId,
                                             NotificationSourceType sourceType, UUID sourceId,
                                             SellerContact seller, String opportunity,
                                             String customerName, String customerPhone, String plate) {
        NotificationContent content = SellerMessages.newOpportunity(
                seller.name(), opportunity, customerName, customerPhone, plate);

        if (seller.notifyEmail()) {
            enqueue(tenantId, unitId, NotificationChannel.EMAIL, NotificationType.SELLER_OPPORTUNITY,
                    sourceType, sourceId, seller.email(), seller.name(), content, null);
        }
        if (seller.notifyWhatsapp() && whatsAppConfigured(unitId)) {
            enqueue(tenantId, unitId, NotificationChannel.WHATSAPP, NotificationType.SELLER_OPPORTUNITY,
                    sourceType, sourceId, seller.phone(), seller.name(), content, null);
        }
    }

    /**
     * Contato do vendedor já materializado. Existe para não passar seis parâmetros soltos e, sobretudo,
     * para que este service não precise carregar {@code Seller} → {@code User} — o listener é
     * {@code @Async} e roda fora da transação, onde relação LAZY estoura.
     */
    public record SellerContact(String name, String email, String phone,
                                boolean notifyEmail, boolean notifyWhatsapp) {}

    /**
     * Enfileira e-mail e WhatsApp para o mesmo fato, <b>respeitando as preferências do associado</b>.
     *
     * <p>Cada canal é isolado num try/catch: a falha ao <b>enfileirar</b> um (banco fora do ar no
     * meio, payload impossível de serializar) não pode suprimir o outro. Note que falha de
     * <b>envio</b> não passa mais por aqui — ela vira linha {@code FALHOU}, que é o ponto da v2.
     *
     * <h2>Canal desligado não gera linha</h2>
     * Mesmo tratamento que a unidade sem WhatsApp já recebia, e pela mesma razão: preferência é
     * configuração, não falha. Uma linha {@code FALHOU} por opt-out inundaria o histórico com um
     * "problema" que o próprio associado criou de propósito e que ninguém deve consertar reenviando.
     *
     * <h2>O lookup mora aqui, e não no listener</h2>
     * O método roda dentro da thread {@code @Async} do listener, sem transação. O
     * {@code customerRepository} é um repositório Spring Data: cada método abre e fecha a própria
     * transação e devolve uma <b>projeção</b>, não a entidade — nenhuma relação LAZY atravessa a
     * fronteira. É o mesmo padrão do {@code NotificationDispatcher} com o {@code findById}.
     */
    void enqueueBoth(UUID tenantId, UUID unitId, NotificationType type,
                     NotificationSourceType sourceType, UUID sourceId, UUID customerId,
                     String recipientName, String email, String phone,
                     NotificationContent content, String dedupeKey) {
        CustomerNotificationPreferences prefs = resolvePreferences(customerId, tenantId);
        if (prefs == null) {
            // Associado soft-deleted entre o evento e o envio. Apagar o cadastro e continuar
            // recebendo e-mail é exatamente o que vira reclamação na ANPD.
            log.debug("Notificação {} ignorada: associado {} não está mais ativo", type, customerId);
            return;
        }

        if (prefs.notifyEmail()) {
            enqueue(tenantId, unitId, NotificationChannel.EMAIL, type, sourceType, sourceId,
                    email, recipientName, withUnsubscribeToken(content, prefs),
                    dedupeKey == null ? null : dedupeKey + ":EMAIL");
        }
        if (prefs.notifyWhatsapp() && whatsAppConfigured(unitId)) {
            enqueue(tenantId, unitId, NotificationChannel.WHATSAPP, type, sourceType, sourceId,
                    phone, recipientName, content, dedupeKey == null ? null : dedupeKey + ":WHATSAPP");
        }
    }

    /**
     * @return as preferências, ou {@code null} quando não há associado a quem respeitar.
     *
     * <p>Distingue dois vazios que parecem o mesmo: {@code customerId} nulo é <b>defeito de quem
     * chama</b> — todos os eventos de associado carregam o id — e cai num default conservador
     * (e-mail sim, WhatsApp não, sem link de descadastro) porque engolir o aviso de um sinistro por
     * causa de um bug nosso é pior que enviá-lo sem preferência; o {@code log.warn} é o que torna o
     * defeito visível. Já o id que <b>não casa com nenhuma linha</b> é o associado soft-deleted, e aí
     * não notificar é a resposta certa, não um contorno.
     */
    private CustomerNotificationPreferences resolvePreferences(UUID customerId, UUID tenantId) {
        if (customerId == null) {
            log.warn("Notificação a associado sem customerId no evento — seguindo com o default de canais");
            return new CustomerNotificationPreferences(null, true, false, null);
        }
        return customerRepository.findNotificationPreferences(customerId, tenantId).orElse(null);
    }

    /**
     * Injeta o token do link "Descadastrar" nas variáveis do template.
     *
     * <p>Vai no payload da notificação, e não é resolvido no dispatch, porque o rodapé precisa
     * funcionar na <b>reentrega</b>: o retry só tem a linha do banco em mãos. O token é estável por
     * associado — reenviar dias depois continua levando ao mesmo lugar.
     *
     * <p>Só no e-mail: o corpo do WhatsApp é texto curto e o descadastro de lá é a própria Meta que
     * oferece, no botão nativo de bloquear o número.
     */
    private static NotificationContent withUnsubscribeToken(NotificationContent content,
                                                            CustomerNotificationPreferences prefs) {
        if (prefs.unsubscribeToken() == null) {
            return content;
        }
        Map<String, Object> vars = new HashMap<>(content.vars() == null ? Map.of() : content.vars());
        vars.put("unsubscribeToken", prefs.unsubscribeToken().toString());
        return new NotificationContent(content.subject(), content.body(), vars);
    }

    /**
     * Unidade com o canal desligado <b>não gera linha</b> de WhatsApp.
     *
     * <p>Canal desligado é configuração, não falha: enfileirar geraria uma linha {@code FALHOU} para
     * <i>toda</i> mudança de status de <i>toda</i> unidade sem WhatsApp, inundando o histórico com um
     * problema que ninguém tem. É o mesmo tratamento que {@code Seller.notifyWhatsapp = false} já
     * recebia.
     *
     * <p>⚠️ Não confundir com "tenant sem template HSM aprovado": ali a linha <b>é</b> criada e falha
     * com a mensagem explicando o erro 131047 — isso é configuração incompleta de um canal que o
     * operador quis ligar, e ele precisa enxergar.
     */
    private boolean whatsAppConfigured(UUID unitId) {
        return contextResolver.resolve(unitId)
                .filter(context -> context.whatsappEnabled()
                        && context.whatsappPhoneNumberId() != null && !context.whatsappPhoneNumberId().isBlank())
                .isPresent();
    }

    private void enqueue(UUID tenantId, UUID unitId, NotificationChannel channel, NotificationType type,
                         NotificationSourceType sourceType, UUID sourceId,
                         String recipient, String recipientName,
                         NotificationContent content, String dedupeKey) {
        if (recipient == null || recipient.isBlank()) {
            // Destinatário sem e-mail/telefone no cadastro. Não é falha: é ausência de dado, e uma
            // linha FALHOU aqui só poluiria o histórico com algo que ninguém pode consertar reenviando.
            log.debug("Notificação {} por {} ignorada: destinatário sem contato", type, channel);
            return;
        }

        try {
            NotificationRequest request = new NotificationRequest(
                    tenantId, unitId, channel, type, sourceType, sourceId,
                    recipient, recipientName,
                    channel == NotificationChannel.EMAIL ? content.subject() : null,
                    content.body(), content.vars(), dedupeKey);

            outbox.enqueue(request).ifPresent(dispatcher::dispatch);
        } catch (Exception e) {
            log.error("Falha ao enfileirar notificação {} por {}: {}", type, channel, e.getMessage());
        }
    }
}
