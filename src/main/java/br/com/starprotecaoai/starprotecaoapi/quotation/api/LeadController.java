package br.com.starprotecaoai.starprotecaoapi.quotation.api;

import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.LeadResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateLeadStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.LeadService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Leads no painel. <b>Não há POST:</b> lead nasce da landing pública, não é digitado à mão — criar um
 * endpoint de criação aqui abriria um caminho paralelo ao funil, com regras diferentes.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/leads")
@RequiredArgsConstructor
@Tag(name = "Leads", description = "Contatos capturados na landing quando o veículo não pôde ser cotado")
public class LeadController {

    private final LeadService leadService;
    private final DataScopeResolver dataScopeResolver;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar leads")
    public ResponseEntity<Page<LeadResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) LeadStatus status,
            @RequestParam(required = false) UUID sellerId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(leadService.list(status, sellerId, scope, pageable));
    }

    @GetMapping("/{leadId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar lead por ID")
    public ResponseEntity<LeadResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID leadId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(leadService.getById(leadId, scope));
    }

    @PutMapping("/{leadId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Atualizar status do lead",
            description = "SELLER incluído de propósito: quem atende precisa marcar o próprio lead como "
                    + "trabalhado. O escopo do service o restringe aos leads dele.")
    public ResponseEntity<LeadResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID leadId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody UpdateLeadStatusRequest request) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(leadService.updateStatus(leadId, request, scope, userDetails.getUserId()));
    }
}
