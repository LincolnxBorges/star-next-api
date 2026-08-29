package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.ApprovedWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.TenantWhatsAppTemplateService;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Mapa, por tenant, de {@code NotificationType → template HSM aprovado na WABA}.
 *
 * <p>Sem uma linha aqui o canal WhatsApp daquele gatilho <b>não entrega</b>: fora da janela de 24h a
 * Meta rejeita texto livre (erro 131047), e o único caminho suportado é um template aprovado — e a
 * aprovação é por WABA, ou seja, por tenant.
 *
 * <h3>Escopo tenant-wide, não por unidade</h3>
 * A rota não tem {@code unitId} porque a tabela não tem: a WABA é do tenant. Por isso o guarda é
 * {@code validateTenantWideAccess} — {@code validateAccess} sozinho deixaria um MANAGER, que é
 * escopado por unidade, mexer na configuração de envio da operadora inteira.
 *
 * <h3>PUT, e não POST</h3>
 * A coleção é um mapa de chave fixa (8 tipos, UNIQUE por tipo). A UNIQUE da V54 não filtra por
 * {@code active}, então desativar não libera o slot: com POST/409, trocar o nome de um template
 * reprovado devolveria conflito para sempre. Com o tipo no path, a operação é idempotente e não há
 * conflito a relatar.
 *
 * <p>⚠️ Template válido <b>não basta</b> para o envio acontecer: a unidade também precisa de
 * {@code whatsappPhoneNumberId} e {@code whatsappEnabled}, que são configuração de {@code Unit}.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/whatsapp/templates")
@RequiredArgsConstructor
@Tag(name = "Templates de WhatsApp",
        description = "Mapeamento por tenant de cada aviso para o template HSM aprovado na WABA")
public class TenantWhatsAppTemplateController {

    private final TenantWhatsAppTemplateService templateService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Listar os templates mapeados do tenant",
            description = "Só o que está cadastrado aqui; não consulta a Meta.")
    public ResponseEntity<List<TenantWhatsAppTemplateResponse>> list(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return ResponseEntity.ok(templateService.list(tenantId));
    }

    @GetMapping("/disponiveis")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Listar os templates que existem na WABA do tenant",
            description = "Consulta a Meta e devolve cada template com o status dele e o veredito de "
                    + "compatibilidade com o envio da plataforma ({{1}} = nome, {{2}} = mensagem). "
                    + "Exige whatsappWabaId e whatsappAccessToken configurados no tenant.")
    public ResponseEntity<List<ApprovedWhatsAppTemplateResponse>> listAvailable(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return ResponseEntity.ok(templateService.listAvailable(tenantId));
    }

    @PutMapping("/{notificationType}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Mapear um aviso para um template HSM",
            description = "Cria ou substitui o mapeamento. Quando o resultado é um mapeamento ativo, o "
                    + "template é validado na WABA antes de gravar: precisa existir no idioma informado, "
                    + "estar APPROVED e ter exatamente duas variáveis no corpo. Desativar não consulta a Meta.")
    public ResponseEntity<TenantWhatsAppTemplateResponse> upsert(
            @PathVariable UUID tenantId,
            @PathVariable NotificationType notificationType,
            @Valid @RequestBody TenantWhatsAppTemplateRequest request) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return ResponseEntity.ok(templateService.upsert(tenantId, notificationType, request));
    }

    @DeleteMapping("/{notificationType}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Remover o mapeamento de um aviso",
            description = "O canal WhatsApp daquele aviso volta a falhar com o motivo do erro 131047. "
                    + "Para suspender temporariamente, prefira desativar (PUT com active=false).")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable NotificationType notificationType) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        templateService.delete(tenantId, notificationType);
        return ResponseEntity.noContent().build();
    }
}
