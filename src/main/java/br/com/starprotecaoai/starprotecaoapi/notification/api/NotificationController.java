package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationQueryService;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Histórico de notificações enviadas pela unidade.
 *
 * <p>⚠️ <b>{@code SELLER} fica de fora dos três endpoints, deliberadamente.</b> {@code Notification}
 * não tem {@code seller_id}, então {@code DataScopeSpecs.ownedBySeller} não a alcança — e a tabela
 * contém e-mail e telefone dos associados de <b>toda</b> a unidade. Liberar {@code SELLER} sem
 * restrição seria vazamento cross-seller; adicionar {@code seller_id} só para isso poluiria a entidade
 * com um campo que 6 dos 8 gatilhos não têm. É decisão registrada, não esquecimento.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/notifications")
@RequiredArgsConstructor
@Tag(name = "Notificações", description = "Histórico de notificações enviadas ao associado e ao vendedor")
public class NotificationController {

    private final NotificationQueryService notificationQueryService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Listar notificações da unidade")
    public ResponseEntity<Page<NotificationResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(required = false) NotificationChannel channel,
            @RequestParam(required = false) NotificationType type,
            @RequestParam(required = false) UUID sourceId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime endDate,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        // validateUnitAccess, não validateAccess: a rota é namespaced por unidade, como no
        // FinancialEntryController. Validar só o tenant deixaria um MANAGER de outra unidade ler
        // o histórico desta.
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(notificationQueryService.list(
                unitId, status, channel, type, sourceId, startDate, endDate, pageable));
    }

    @GetMapping("/{notificationId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Detalhar uma notificação")
    public ResponseEntity<NotificationResponse> get(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID notificationId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(notificationQueryService.get(unitId, notificationId));
    }

    /**
     * Reenvia uma notificação que falhou. Restrito a {@code OWNER}/{@code ADMIN}: dispara mensagem
     * real para o associado, e quem corrige a causa (template HSM, chave da Resend) é quem administra.
     */
    @PostMapping("/{notificationId}/retry")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Reenviar uma notificação que falhou")
    public ResponseEntity<NotificationResponse> retry(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID notificationId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(notificationQueryService.retry(unitId, notificationId));
    }
}
