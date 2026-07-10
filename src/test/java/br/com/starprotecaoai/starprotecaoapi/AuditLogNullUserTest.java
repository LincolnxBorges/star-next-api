package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.audit.domain.entity.AuditLog;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.repository.AuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Ações de sistema (jobs @Scheduled, fluxo WhatsApp) auditam sem usuário autenticado. Após a V45, um
 * audit log com user_id NULL persiste — antes o NOT NULL revertia a transação de negócio inteira.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class AuditLogNullUserTest {

    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void systemAuditLogWithNullUserIdIsPersisted() {
        AuditLog log = AuditLog.builder()
                .tenantId(SEED_TENANT)
                .entityType(AuditEntityType.QUOTATION)
                .entityId(UUID.randomUUID())
                .action("STATUS_CHANGED")
                .oldValue("PENDING")
                .userId(null)          // ação de sistema
                .userName("SYSTEM")
                .build();

        AuditLog saved = auditLogRepository.saveAndFlush(log);

        assertThat(saved.getId()).isNotNull();
        assertThat(saved.getUserId()).isNull();
        assertThat(saved.getUserName()).isEqualTo("SYSTEM");
    }
}
