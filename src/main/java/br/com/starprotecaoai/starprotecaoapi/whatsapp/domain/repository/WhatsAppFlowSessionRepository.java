package br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.enums.FlowSessionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface WhatsAppFlowSessionRepository extends JpaRepository<WhatsAppFlowSession, UUID> {

    Optional<WhatsAppFlowSession> findByFlowToken(String flowToken);

    Optional<WhatsAppFlowSession> findFirstByCustomerPhoneAndUnit_IdAndStatusAndExpiresAtAfter(
            String customerPhone, UUID unitId, FlowSessionStatus status, OffsetDateTime now);

    @Modifying
    @Query("UPDATE WhatsAppFlowSession s SET s.status = :expired WHERE s.status = :pending AND s.expiresAt < :now")
    int expirePendingSessions(
            @Param("expired") FlowSessionStatus expired,
            @Param("pending") FlowSessionStatus pending,
            @Param("now") OffsetDateTime now);
}
