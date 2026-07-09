package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowSessionService;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.repository.WhatsAppFlowSessionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova a conclusão idempotente do Flow (P1, fecha o #6): claimForCompletion reivindica a sessão
 * exatamente uma vez (PENDING→COMPLETED) e valida expiração + unit/telefone — as reentregas de webhook
 * da Meta não criam cotações duplicadas.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class WhatsAppFlowSessionClaimTest {

    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");
    private static final String PHONE = "5591999990000";

    @Autowired private UnitRepository unitRepository;
    @Autowired private WhatsAppFlowSessionRepository sessionRepository;
    @Autowired private WhatsAppFlowSessionService sessionService;
    @PersistenceContext private EntityManager em;

    private Unit newUnit() {
        return unitRepository.saveAndFlush(Unit.builder()
                .tenant(em.getReference(Tenant.class, SEED_TENANT))
                .slug("wa-" + UUID.randomUUID())
                .name("WA Unit")
                .whatsappPhoneNumberId("PN-" + UUID.randomUUID())
                .whatsappEnabled(true)
                .build());
    }

    private String newSession(Unit unit, String phone, OffsetDateTime expiresAt) {
        String token = "tok-" + UUID.randomUUID();
        sessionRepository.saveAndFlush(WhatsAppFlowSession.builder()
                .unit(unit)
                .tenant(em.getReference(Tenant.class, SEED_TENANT))
                .customerPhone(phone)
                .flowToken(token)
                .expiresAt(expiresAt)
                .build());
        return token;
    }

    @Test
    void claim_succeedsOnce_thenIsIdempotent() {
        Unit unit = newUnit();
        String token = newSession(unit, PHONE, OffsetDateTime.now().plusHours(1));

        assertThat(sessionService.claimForCompletion(token, unit.getId(), PHONE)).isTrue();
        // reentrega da Meta: mesma sessão já concluída → no-op
        assertThat(sessionService.claimForCompletion(token, unit.getId(), PHONE)).isFalse();
    }

    @Test
    void claim_fails_forWrongPhone() {
        Unit unit = newUnit();
        String token = newSession(unit, PHONE, OffsetDateTime.now().plusHours(1));

        assertThat(sessionService.claimForCompletion(token, unit.getId(), "5591000000000")).isFalse();
    }

    @Test
    void claim_fails_forExpiredSession() {
        Unit unit = newUnit();
        String token = newSession(unit, PHONE, OffsetDateTime.now().minusMinutes(1));

        assertThat(sessionService.claimForCompletion(token, unit.getId(), PHONE)).isFalse();
    }
}
