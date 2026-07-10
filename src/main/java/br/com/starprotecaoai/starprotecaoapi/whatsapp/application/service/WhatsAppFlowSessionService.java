package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.enums.FlowSessionStatus;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.repository.WhatsAppFlowSessionRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class WhatsAppFlowSessionService {

    private static final Duration SESSION_TTL = Duration.ofHours(2);
    private static final String FLOW_CTA_TEXT = "Cotar agora";

    private final WhatsAppFlowSessionRepository sessionRepository;
    private final WhatsAppCloudApiClient cloudApiClient;
    private final QuotationRepository quotationRepository;

    /**
     * Ponto de entrada para uma mensagem recebida de um cliente.
     *
     * - Se existe sessão PENDING < 2h: envia lembrete de texto
     * - Se não existe: cria nova sessão e dispara o Flow
     *
     * @return true se novo Flow foi disparado, false se lembrete foi enviado
     */
    @Transactional
    public boolean handleIncomingMessage(Unit unit, Tenant tenant, String customerPhone) {
        Optional<WhatsAppFlowSession> activeSession = sessionRepository
                .findFirstByCustomerPhoneAndUnit_IdAndStatusAndExpiresAtAfter(
                        customerPhone, unit.getId(), FlowSessionStatus.PENDING, OffsetDateTime.now());

        if (activeSession.isPresent()) {
            log.info("Sessão ativa encontrada para {} na unit {} — enviando lembrete", customerPhone, unit.getId());
            cloudApiClient.sendTextMessage(
                    unit.getWhatsappPhoneNumberId(),
                    tenant.getWhatsappAccessToken(),
                    customerPhone,
                    "Olá! Seu formulário de cotação ainda está aberto. " +
                    "Basta abrir a conversa e clicar no botão para preencher. 😊");
            return false;
        }

        WhatsAppFlowSession session = createSession(unit, tenant, customerPhone);
        String messageId = cloudApiClient.sendFlowMessage(
                unit.getWhatsappPhoneNumberId(),
                tenant.getWhatsappAccessToken(),
                customerPhone,
                tenant.getWhatsappFlowId(),
                session.getFlowToken(),
                FLOW_CTA_TEXT,
                Map.of());

        // Se o envio falhou (token expirado, Flow não publicado, rate limit — o client retorna null),
        // remove a sessão recém-criada: senão ela fica PENDING por 2h e toda mensagem seguinte cai no
        // ramo de "lembrete" apontando para um Flow que nunca chegou.
        if (messageId == null) {
            log.warn("Falha ao disparar Flow para {} na unit {} — removendo sessão PENDING órfã",
                    customerPhone, unit.getId());
            sessionRepository.delete(session);
            return false;
        }

        log.info("Novo Flow disparado para {} na unit {} (token={})",
                customerPhone, unit.getId(), session.getFlowToken());
        return true;
    }

    @Transactional
    public WhatsAppFlowSession createSession(Unit unit, Tenant tenant, String customerPhone) {
        WhatsAppFlowSession session = WhatsAppFlowSession.builder()
                .unit(unit)
                .tenant(tenant)
                .customerPhone(customerPhone)
                .flowToken(UUID.randomUUID().toString())
                .status(FlowSessionStatus.PENDING)
                .expiresAt(OffsetDateTime.now().plus(SESSION_TTL))
                .build();
        // saveAndFlush: sob duas mensagens quase simultâneas do mesmo cliente, o índice único parcial
        // (customer_phone, unit_id) WHERE status='PENDING' (V44) faz a segunda falhar AQUI, antes de
        // disparar um segundo Flow — em vez de só no commit.
        return sessionRepository.saveAndFlush(session);
    }

    /**
     * Reivindica a sessão para conclusão (PENDING→COMPLETED) de forma atômica e idempotente. Retorna true se
     * esta chamada reivindicou a sessão; false se ela não é reivindicável (inexistente/expirada/já concluída,
     * ou unit/telefone divergentes) — nesse caso o caller deve tratar como no-op, sem criar cotação.
     */
    @Transactional
    public boolean claimForCompletion(String flowToken, UUID unitId, String customerPhone) {
        return sessionRepository.completeIfClaimable(flowToken, unitId, customerPhone,
                OffsetDateTime.now(), FlowSessionStatus.PENDING, FlowSessionStatus.COMPLETED) == 1;
    }

    @Transactional
    public void completeSession(String flowToken, UUID quotationId) {
        sessionRepository.findByFlowToken(flowToken).ifPresentOrElse(
                session -> {
                    session.setStatus(FlowSessionStatus.COMPLETED);
                    if (quotationId != null) {
                        session.setQuotation(quotationRepository.getReferenceById(quotationId));
                    }
                    sessionRepository.save(session);
                    log.info("Sessão {} concluída, cotação={}", flowToken, quotationId);
                },
                () -> log.warn("Sessão não encontrada para flowToken={}", flowToken)
        );
    }

    public Optional<WhatsAppFlowSession> findByFlowToken(String flowToken) {
        return sessionRepository.findByFlowToken(flowToken);
    }

    /** Expira sessões PENDING cujo prazo já venceu. Roda a cada hora. */
    @Scheduled(fixedDelay = 3_600_000)
    @Transactional
    public void expireOldSessions() {
        int expired = sessionRepository.expirePendingSessions(
                FlowSessionStatus.EXPIRED, FlowSessionStatus.PENDING, OffsetDateTime.now());
        if (expired > 0) {
            log.info("Sessões expiradas: {}", expired);
        }
    }
}
