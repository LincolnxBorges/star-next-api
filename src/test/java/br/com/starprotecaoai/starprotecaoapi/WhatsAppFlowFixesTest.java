package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowSessionService;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.enums.FlowSessionStatus;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.repository.WhatsAppFlowSessionRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.Hibernate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Cobre os 2 P0 do WhatsApp Flows:
 *  - o webhook acessa campos do tenant fora de transação → o finder faz JOIN FETCH (sem LazyInit);
 *  - completeSession com quotationId null não pode mais dar NPE (a cotação/sessão eram revertidas e o
 *    webhook respondia 500).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class WhatsAppFlowFixesTest {

    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @Autowired private UnitRepository unitRepository;
    @Autowired private WhatsAppFlowSessionRepository sessionRepository;
    @Autowired private WhatsAppFlowSessionService sessionService;
    @PersistenceContext private EntityManager em;

    private Unit createWhatsappUnit(String phoneNumberId) {
        Tenant tenant = em.getReference(Tenant.class, SEED_TENANT);
        return unitRepository.saveAndFlush(Unit.builder()
                .tenant(tenant)
                .slug("wa-" + UUID.randomUUID())
                .name("WA Unit")
                .whatsappPhoneNumberId(phoneNumberId)
                .whatsappEnabled(true)
                .build());
    }

    @Test
    void finder_joinFetchesTenant_soNoLazyInitOutsideTx() {
        String phoneNumberId = "PN-" + UUID.randomUUID();
        createWhatsappUnit(phoneNumberId);
        em.flush();
        em.clear(); // força recarregar do banco: prova o JOIN FETCH, não o cache de 1º nível

        Optional<Unit> found = unitRepository.findByWhatsappPhoneNumberIdWithTenant(phoneNumberId);

        assertThat(found).isPresent();
        assertThat(Hibernate.isInitialized(found.get().getTenant())).isTrue();
    }

    @Test
    void completeSession_withNullQuotation_completesWithoutNpe() {
        Unit unit = createWhatsappUnit("PN-" + UUID.randomUUID());
        String flowToken = "tok-" + UUID.randomUUID();
        sessionRepository.saveAndFlush(WhatsAppFlowSession.builder()
                .unit(unit)
                .tenant(em.getReference(Tenant.class, SEED_TENANT))
                .customerPhone("5591999990000")
                .flowToken(flowToken)
                .expiresAt(OffsetDateTime.now().plusHours(2))
                .build());

        assertThatCode(() -> sessionService.completeSession(flowToken, null))
                .doesNotThrowAnyException();

        WhatsAppFlowSession reloaded = sessionRepository.findByFlowToken(flowToken).orElseThrow();
        assertThat(reloaded.getStatus()).isEqualTo(FlowSessionStatus.COMPLETED);
    }
}
