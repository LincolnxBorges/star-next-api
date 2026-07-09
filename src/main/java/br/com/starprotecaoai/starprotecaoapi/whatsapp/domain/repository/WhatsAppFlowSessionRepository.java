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

    /**
     * Reivindica a sessão para conclusão de forma atômica e idempotente: só vira PENDING→COMPLETED se ainda
     * estiver PENDING, não-expirada, e pertencer à mesma unit/telefone do webhook. Retorna 1 se reivindicou,
     * 0 caso contrário (inexistente/expirada/já concluída/divergente) — garante exatamente-uma conclusão sob
     * as reentregas de webhook da Meta, evitando cotações duplicadas.
     */
    @Modifying
    @Query("UPDATE WhatsAppFlowSession s SET s.status = :completed "
            + "WHERE s.flowToken = :flowToken AND s.status = :pending AND s.expiresAt > :now "
            + "AND s.unit.id = :unitId AND s.customerPhone = :phone")
    int completeIfClaimable(
            @Param("flowToken") String flowToken,
            @Param("unitId") UUID unitId,
            @Param("phone") String phone,
            @Param("now") OffsetDateTime now,
            @Param("pending") FlowSessionStatus pending,
            @Param("completed") FlowSessionStatus completed);
}
