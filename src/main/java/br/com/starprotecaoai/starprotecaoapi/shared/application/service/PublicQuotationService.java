package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CaptureLeadRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.LeadService;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicFunnelResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.LandingResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.LandingResponse.*;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Orquestra o funil público (sem auth): resolve a unidade ATIVA <em>dentro do tenant informado</em>,
 * recomputa veículo + pricing no servidor e delega a criação da cotação. Mantém o
 * {@code PublicController} fino (só delegação) e centraliza aqui o gate de isolamento do funil.
 *
 * <h2>Por que o {@code tenantId} vem no path e não é "confiado"</h2>
 * Não há JWT neste caminho — não existe identidade contra a qual validar, e por isso
 * {@code TenantAccessValidator} não se aplica (ver Javadoc do {@code PublicController}). O
 * {@code tenantId} aqui não é credencial: é <em>discriminador</em>, e a única coisa que ele autoriza é
 * operar na unidade que pertence a ele. Toda resolução de unidade é feita pelo <b>par</b>
 * {@code (tenantId, unit)} — {@code unitId} do cliente A com {@code tenantId} do cliente B devolve 404,
 * e não há valor que o visitante possa forjar que amplie o alcance para além do funil do próprio tenant.
 *
 * <p>O par também fecha o buraco anterior: com {@code unitId} cru no path e resolução por
 * {@code findByIdAndActive}, um UUID adivinhado/vazado permitia injetar lead anônimo em qualquer
 * unidade ativa da plataforma, consumindo round-robin e sujando métrica de vendedor alheio.
 *
 * <p>{@code unit.active} e {@code tenant.active} são filtrados na própria query: desativar a filial
 * ou suspender a operadora fecha o funil (404).
 */
@Service
@RequiredArgsConstructor
public class PublicQuotationService {

    private final UnitRepository unitRepository;
    private final QuotationService quotationService;
    private final LeadService leadService;
    private final VehicleLookupService vehicleLookupService;

    /**
     * Passo 1 do funil: resolve a unidade e devolve tudo que a landing precisa para se montar.
     *
     * <p>O {@link LandingResponse} é <b>allowlist campo a campo</b> — a entidade {@code Tenant} nunca
     * é serializada aqui, porque carrega credenciais cifradas do WhatsApp.
     */
    @Transactional(readOnly = true)
    public LandingResponse getUnitBySlug(UUID tenantId, String slug) {
        Unit unit = unitRepository.findActiveBySlugAndActiveTenant(slug, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        Tenant tenant = unit.getTenant();
        return new LandingResponse(
                new UnitInfo(unit.getId(), unit.getSlug(), unit.getName(),
                        unit.getAddress(), unit.getCity(), unit.getState(),
                        // Contato da filial quando houver; senão o do tenant. Resolver aqui evita que
                        // cada consumidor precise lembrar da regra — e um deles esqueceria.
                        firstNonBlank(unit.getPhone(), tenant.getPhone()),
                        firstNonBlank(unit.getEmail(), tenant.getEmail())),
                new TenantInfo(tenant.getId(), tenant.getName(),
                        tenant.getLogoUrl(), tenant.getPrimaryColor(),
                        tenant.getCnpj(), tenant.getPhone(), tenant.getEmail(),
                        new AddressInfo(tenant.getAddressStreet(), tenant.getAddressNumber(),
                                tenant.getAddressComplement(), tenant.getAddressNeighborhood(),
                                tenant.getAddressCity(), tenant.getAddressState(),
                                tenant.getAddressCep())),
                // Pixel da filial quando houver; senão o da operadora. Mesmo fallback do contato, e
                // pelo mesmo motivo de resolvê-lo aqui: a landing lê `analytics.*` sem saber — nem
                // precisar saber — qual nível respondeu. O formato do AnalyticsInfo não mudou.
                new AnalyticsInfo(
                        firstNonBlank(unit.getMetaPixelId(), tenant.getMetaPixelId()),
                        firstNonBlank(unit.getGaMeasurementId(), tenant.getGaMeasurementId())));
    }

    @Transactional(readOnly = true)
    public VehicleLookupResponse lookupVehicle(UUID tenantId, UUID unitId, VehicleLookupRequest request) {
        Unit unit = resolveActiveUnit(tenantId, unitId);
        return vehicleLookupService.lookup(unit.getTenant().getId(), unitId, request);
    }

    /**
     * Passo 3 do funil. Tem <b>duas saídas legítimas</b>: cotação com preço, ou lead capturado quando o
     * veículo não pôde ser cotado — ver {@link PublicFunnelResponse}.
     */
    @Transactional
    public PublicFunnelResponse createQuotation(UUID tenantId, UUID unitId, PublicQuotationRequest request) {
        Unit unit = resolveActiveUnit(tenantId, unitId);
        UUID resolvedTenantId = unit.getTenant().getId();

        // Recalcula veículo + pricing no servidor a partir da placa (FIPE, blacklist, limite, regra).
        // NUNCA confiar em fipeValue/monthlyFee/adesão do payload público — tudo é reautorizado aqui.
        VehicleLookupResponse lookup = vehicleLookupService.lookup(resolvedTenantId, unitId,
                new VehicleLookupRequest(request.plate(), request.clientCategory(), request.usageType()));
        if (!lookup.success()) {
            return handleFailedLookup(resolvedTenantId, unitId, request, lookup);
        }
        VehicleResponse vehicle = lookup.vehicle();
        PricingCalculationResult pricing = lookup.pricing();

        CreateQuotationRequest quotationRequest = new CreateQuotationRequest(
                request.customerName(),
                // Placeholder ÚNICO por lead sem e-mail: um e-mail fixo colapsaria todos os leads sem
                // e-mail da unidade num só Customer (o find-or-create casaria o mesmo registro).
                // `.invalid` é reservado pela RFC 2606 e garantidamente não resolve. O domínio anterior
                // (semcadastro.com) é registrável por qualquer um — quem o registrasse passaria a
                // receber e-mail destinado a associados desta plataforma.
                //
                // firstNonBlank, e não `!= null`: a landing manda `null` quando o campo fica vazio, mas
                // um chamador direto manda `""` — que passava batido e virava o tal e-mail fixo. O
                // findOrCreateByEmail casava o mesmo Customer a cada chamada e produzia exatamente o
                // colapso que este placeholder existe para evitar.
                firstNonBlank(request.customerEmail(),
                        "lead+" + UUID.randomUUID() + "@semcadastro.invalid"),
                request.customerPhone(),
                null,
                new CreateCustomerAddressRequest(
                        request.cep(), request.street(), request.number(),
                        request.complement(), request.neighborhood(),
                        request.city(), request.state()),
                vehicle.plate(), vehicle.brand(), vehicle.model(), vehicle.year(),
                vehicle.fipeValue(), vehicle.fipeCode(), vehicle.fuel(), vehicle.color(),
                vehicle.category(), request.usageType(),
                pricing.monthlyFee(), pricing.participationQuota(),
                pricing.adesao(), pricing.adesaoComDesconto(),
                null, null,
                request.whatsappOptIn()
        );

        return PublicFunnelResponse.ofQuotation(
                quotationService.create(resolvedTenantId, unitId, null, quotationRequest,
                        landingOrigin(request)));
    }

    /**
     * Lookup falhou. Antes, <b>qualquer</b> falha virava 400 e o contato era jogado fora — inclusive o
     * {@code OVER_LIMIT}, que é lead qualificado (carro caro, dono interessado), e o
     * {@code FIPE_NOT_FOUND} de unidade recém-criada <em>sem nenhuma regra de preço</em>, que cai neste
     * caminho em 100% das visitas.
     *
     * <p>Agora os quatro erros com {@code saveAsLead = true} ({@code NOT_FOUND}, {@code OVER_LIMIT},
     * {@code API_ERROR}, {@code FIPE_NOT_FOUND}) capturam o lead e a landing promete contato. Só
     * {@code BLACKLISTED} continua sendo 400 — é o único com {@code saveAsLead = false}, e por bom
     * motivo: não se promete atendimento a quem a unidade decidiu não atender.
     *
     * <p>A decisão é lida do próprio {@code saveAsLead} do lookup, não de uma lista de enums repetida
     * aqui: quem conhece a política é o {@code VehicleLookupService}, e duplicar a regra garantiria
     * que as duas divergissem.
     */
    private PublicFunnelResponse handleFailedLookup(UUID tenantId, UUID unitId,
                                                    PublicQuotationRequest request,
                                                    VehicleLookupResponse lookup) {
        if (!lookup.saveAsLead()) {
            throw new IllegalArgumentException(lookup.errorMessage() != null
                    ? lookup.errorMessage() : "Não foi possível cotar este veículo");
        }

        leadService.capture(tenantId, unitId, new CaptureLeadRequest(
                request.customerName(), request.customerEmail(), request.customerPhone(),
                request.cep(), request.street(), request.number(), request.complement(),
                request.neighborhood(), request.city(), request.state(),
                request.plate(), lookup.error(), lookup.vehicle(), landingOrigin(request)));

        return PublicFunnelResponse.ofLead(lookup.error(), lookup.errorMessage());
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return (preferred != null && !preferred.isBlank()) ? preferred : fallback;
    }

    /**
     * Tudo que sai deste service nasceu na landing — a origem é constante e os UTM vêm da query string
     * que o navegador repassou. O visitante não escolhe {@code source}: ele é do endpoint.
     */
    private TrafficOrigin landingOrigin(PublicQuotationRequest request) {
        return TrafficOrigin.landing(request.utmSource(), request.utmMedium(),
                request.utmCampaign(), request.utmContent(), request.utmTerm());
    }

    /**
     * Resolve a unidade pelo <b>par</b> {@code (tenantId, unitId)}, e só se unidade e tenant estiverem
     * ATIVOS. Unidade de outro tenant, filial desativada ou operadora suspensa: 404 — a mesma resposta
     * para os três, de propósito, para não transformar o funil público num oráculo de existência.
     */
    private Unit resolveActiveUnit(UUID tenantId, UUID unitId) {
        return unitRepository.findActiveByIdAndActiveTenant(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));
    }
}
