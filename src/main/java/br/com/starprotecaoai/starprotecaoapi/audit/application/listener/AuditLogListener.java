package br.com.starprotecaoai.starprotecaoapi.audit.application.listener;

import br.com.starprotecaoai.starprotecaoapi.audit.application.service.AuditLogService;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.event.FinancialEntryStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.event.SellerStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuditLogListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onSinistroStatusChanged(SinistroStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.SINISTRO,
                event.sinistroId(),
                event.claimNumber(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onContractStatusChanged(ContractStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.CONTRACT,
                event.contractId(),
                event.contractNumber(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onQuotationStatusChanged(QuotationStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.QUOTATION,
                event.quotationId(),
                event.vehiclePlate(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    /**
     * Fecha a lacuna de rastro do lead: o {@code LeadStatusChangedEvent} era publicado e <b>ninguém o
     * consumia</b> — nem notificação, nem auditoria. Descartar um lead é uma decisão comercial com
     * motivo obrigatório, e até aqui não havia registro de quem a tomou.
     *
     * <p>Síncrono, como os outros cinco: a auditoria grava dentro da mesma transação da mudança.
     */
    @EventListener
    public void onLeadStatusChanged(LeadStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.LEAD,
                event.leadId(),
                // Lead não tem número sequencial; a placa é o identificador humano, como na cotação.
                event.vehiclePlate(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onFinancialEntryStatusChanged(FinancialEntryStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.FINANCIAL_ENTRY,
                event.financialEntryId(),
                null,
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onSellerStatusChanged(SellerStatusChangedEvent event) {
        auditLogService.log(
                event.tenantId(),
                AuditEntityType.SELLER,
                event.sellerId(),
                null, // seller não tem número legível — como FINANCIAL_ENTRY
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                getCurrentUserId(),
                getCurrentUserName());
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails principal) {
            return principal.getUserId();
        }
        return null;
    }

    private String getCurrentUserName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails principal) {
            return principal.getEmail();
        }
        return "SYSTEM";
    }
}
