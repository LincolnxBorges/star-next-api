package br.com.starprotecaoai.starprotecaoapi.account.api;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.PublicTenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.TenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
@Tag(name = "Tenants", description = "Gerenciamento de tenants")
public class TenantController {

    private final TenantService tenantService;
    private final TenantAccessValidator tenantAccessValidator;

    @Operation(summary = "Criar tenant")
    @PostMapping
    public ResponseEntity<TenantResponse> create(
            @Valid @RequestBody CreateTenantRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tenantService.create(request, userDetails.getUserId()));
    }

    @Operation(summary = "Listar meus tenants")
    @GetMapping("/me")
    public ResponseEntity<List<TenantResponse>> getMyTenants(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(tenantService.getMyTenants(userDetails.getUserId()));
    }

    @Operation(summary = "Buscar tenant por slug (público — só branding)")
    @GetMapping("/slug/{slug}")
    public ResponseEntity<PublicTenantResponse> getBySlug(@PathVariable String slug) {
        return ResponseEntity.ok(tenantService.getBySlug(slug));
    }

    @Operation(summary = "Buscar tenant por domínio customizado (público — só branding)")
    @GetMapping("/domain/{domain}")
    public ResponseEntity<PublicTenantResponse> getByDomain(@PathVariable String domain) {
        return ResponseEntity.ok(tenantService.getByDomain(domain));
    }

    @Operation(summary = "Buscar tenant por ID")
    @GetMapping("/{tenantId}")
    public ResponseEntity<TenantResponse> getById(
            @PathVariable UUID tenantId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(tenantService.getById(tenantId));
    }

    @Operation(summary = "Atualizar tenant")
    @PutMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<TenantResponse> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(tenantService.update(tenantId, request));
    }

    @Operation(summary = "Excluir tenant")
    @DeleteMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<Void> delete(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateAccess(tenantId);
        tenantService.delete(tenantId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Registrar Flow WhatsApp na WABA do tenant",
               description = "Cria e faz upload do Flow JSON na WABA configurada. " +
                             "Requer whatsappWabaId e whatsappAccessToken já configurados. " +
                             "O Flow é criado em DRAFT — publique no Meta Flow Builder após revisar.")
    @PostMapping("/{tenantId}/whatsapp/register-flow")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<TenantResponse> registerWhatsAppFlow(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(tenantService.registerWhatsAppFlow(tenantId));
    }
}
