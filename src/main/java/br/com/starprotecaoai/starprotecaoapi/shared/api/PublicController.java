package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.infrastructure.CepLookupService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicFunnelResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.LandingResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.service.PublicQuotationService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Funil de cotação PÚBLICO (landing por unidade, em domínio próprio do cliente).
 *
 * <h2>⚠️ Desvio deliberado de dois invariantes do projeto — não "corrigir"</h2>
 * Todo controller desta API é namespaced por tenant, chama
 * {@code tenantAccessValidator.validateAccess(tenantId)} na primeira linha de cada handler e leva
 * {@code @PreAuthorize} por role. <b>Este não leva nenhum dos dois</b>, e isso é intencional:
 *
 * <ul>
 *   <li>a rota é {@code permitAll} no {@code SecurityConfig} ({@code /api/v1/public/**}) porque o
 *       visitante da landing é anônimo — <b>não existe JWT</b>, logo não existe
 *       {@code TenantContextHolder} preenchido nem identidade contra a qual validar. Chamar
 *       {@code validateAccess} aqui lançaria 403 em 100% das requisições e fecharia o funil;</li>
 *   <li>pelo mesmo motivo não há papel a autorizar: {@code @PreAuthorize} sobre um principal anônimo
 *       nega tudo.</li>
 * </ul>
 *
 * <h2>O que substitui o gate, então</h2>
 * O {@code tenantId} do path <b>não é credencial</b> — é discriminador, resolvido pela landing a
 * partir do host ({@code GET /api/v1/tenants/domain/{domain}}, que já filtra tenant ativo e casa com
 * a coluna {@code UNIQUE tenants.custom_domain}, verificada por DNS e TLS antes de a requisição
 * chegar). O isolamento real acontece no {@code PublicQuotationService}, que resolve a unidade
 * sempre pelo <b>par</b> {@code (tenantId, unitId|slug)} e só quando unidade e tenant estão ativos.
 * Consequência: {@code unitId} do cliente A com {@code tenantId} do cliente B devolve 404, e nenhum
 * valor forjável no path amplia o alcance para além do funil do próprio tenant.
 *
 * <p>Preço e dados do veículo <b>nunca</b> vêm do corpo: são reautorizados no servidor a partir da
 * placa (FIPE + blacklist + regra de preço da unidade). {@code PublicQuotationRequest} não tem
 * nenhum campo monetário.
 *
 * <p>Vazão é contida pelo rate limit de {@code /api/v1/public/tenants/**}
 * ({@code PublicRateLimitFilter}) — endpoint anônimo que dispara duas APIs pagas por chamada.
 *
 * @see br.com.starprotecaoai.starprotecaoapi.shared.application.service.PublicQuotationService
 * @see br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.PublicRateLimitFilter
 */
@RestController
@RequestMapping("/api/v1/public/tenants/{tenantId}")
@RequiredArgsConstructor
@Tag(name = "Público", description = "Funil de cotação pública (sem auth), escopado por tenant")
public class PublicController {

    private final PublicQuotationService publicQuotationService;
    private final CepLookupService cepLookupService;

    @Operation(summary = "Buscar unidade por slug dentro do tenant",
            description = "Slug é único POR TENANT; sem o tenantId a resolução é ambígua entre clientes.")
    @GetMapping("/units/slug/{unitSlug}")
    public ResponseEntity<LandingResponse> getUnitBySlug(
            @PathVariable UUID tenantId,
            @PathVariable String unitSlug) {
        return ResponseEntity.ok(publicQuotationService.getUnitBySlug(tenantId, unitSlug));
    }

    /**
     * Autopreenchimento de endereço no formulário. Delega ao mesmo {@code CepLookupService} do
     * endpoint autenticado — nenhuma lógica nova.
     *
     * <h2>Por que sob {@code /tenants/{tenantId}} se CEP não é dado de tenant</h2>
     * O {@code tenantId} aqui <b>não autoriza nada</b> e nem é lido: serve para a rota cair sob o
     * prefixo que o {@code PublicRateLimitFilter} vigia. Fora dele, este endpoint — que dispara uma
     * chamada externa por requisição — nasceria sem freio, que é exatamente o custo registrado na
     * Fase 0 ("endpoint público fora do prefixo tenants/ nasce sem freio"). De quebra, mantém a forma
     * das outras três rotas do funil.
     *
     * <p>Por isso o {@code tenantId} não é declarado como parâmetro: seria ruído sugerindo um uso que
     * não existe.
     */
    @Operation(summary = "Consultar endereço por CEP",
            description = "Autopreenchimento do formulário. Devolve 404 para CEP inexistente e 400 para malformado.")
    @GetMapping("/cep/{cep}")
    public ResponseEntity<CepResponse> lookupCep(@PathVariable String cep) {
        return ResponseEntity.ok(cepLookupService.lookup(cep));
    }

    @Operation(summary = "Consultar veículo por placa",
            description = "Recomputa FIPE, blacklist, categoria e pricing no servidor.")
    @PostMapping("/units/{unitId}/vehicles/lookup")
    public ResponseEntity<VehicleLookupResponse> lookupVehicle(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody VehicleLookupRequest request) {
        return ResponseEntity.ok(publicQuotationService.lookupVehicle(tenantId, unitId, request));
    }

    @Operation(summary = "Enviar o formulário de cotação",
            description = "Duas saídas: cotação PENDING com preço, ou lead capturado quando o veículo não "
                    + "pôde ser cotado (o corpo diz qual). Valores monetários do corpo são ignorados.")
    @PostMapping("/units/{unitId}/quotations")
    public ResponseEntity<PublicFunnelResponse> createQuotation(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody PublicQuotationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(publicQuotationService.createQuotation(tenantId, unitId, request));
    }
}
