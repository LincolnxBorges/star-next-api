package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerInteractionRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.ConsentSource;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerInteractionService;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerService;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionType;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse.*;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateQuotationStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import br.com.starprotecaoai.starprotecaoapi.shared.util.VehicleDescriptions;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.CreateVehicleData;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class QuotationService {

    private static final int EXPIRATION_DAYS = 7;

    private final QuotationRepository quotationRepository;
    private final CustomerService customerService;
    private final CustomerRepository customerRepository;
    private final VehicleService vehicleService;
    private final RoundRobinService roundRobinService;
    private final CustomerInteractionService interactionService;
    private final SellerRepository sellerRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final PricingRuleService pricingRuleService;

    /**
     * @param origin de onde veio a cotação. Vem do <b>ponto de entrada</b>, nunca do corpo — ver
     *               {@link TrafficOrigin}. Sem isso, cotação da landing, do WhatsApp Flows e digitada no
     *               painel ficam indistinguíveis, e um funil que zera passa despercebido.
     * @param manualPricingAllowed se o autor pode informar mensalidade/participação quando não há
     *                             regra de preço (gestão no painel). Landing e WhatsApp passam
     *                             {@code false} — ver {@link #resolvePricing}.
     */
    @Transactional
    public QuotationResponse create(UUID tenantId, UUID unitId, UUID authorId,
                                    CreateQuotationRequest request, TrafficOrigin origin,
                                    boolean manualPricingAllowed) {
        Tenant tenant = findTenantOrThrow(tenantId);
        Unit unit = findUnitOrThrow(unitId, tenantId);

        // Antes de qualquer escrita: preço inválido não deve criar associado nem veículo.
        PricingCalculationResult pricing = resolvePricing(tenantId, unitId, request, manualPricingAllowed);

        // Find or create customer
        CreateCustomerRequest customerRequest = new CreateCustomerRequest(
                request.customerName(),
                request.customerEmail(),
                request.customerPhone(),
                request.customerCpf(),
                request.customerAddress(),
                request.whatsappOptIn()
        );
        CustomerResponse customerResponse = customerService.findOrCreateByEmail(
                tenantId, unitId, customerRequest, consentSourceOf(origin));

        // Create vehicle
        Vehicle vehicle = vehicleService.create(tenantId, unitId, new CreateVehicleData(
                request.plate(), request.brand(), request.model(), request.year(),
                request.fipeValue(), request.fipeCode(), request.fuel(), request.color(),
                request.category(), request.usageType()
        ));

        // Assign seller
        Seller seller;
        if (request.sellerId() != null) {
            seller = sellerRepository.findByIdAndTenantId(request.sellerId(), tenantId)
                    .orElseThrow(() -> new EntityNotFoundException("Vendedor não encontrado"));
            if (seller.getStatus() != SellerStatus.ACTIVE) {
                throw new IllegalArgumentException("Vendedor não está ativo");
            }
            if (!sellerUnitAssignmentRepository.existsBySellerIdAndUnitId(seller.getId(), unitId)) {
                throw new IllegalArgumentException("Vendedor não está associado a esta unidade");
            }
        } else if (authorId != null) {
            // Auto-atribuição só se o autor for um vendedor ELEGÍVEL (ACTIVE + vinculado a esta unidade),
            // mesmas regras do branch de sellerId explícito; caso contrário cai no round-robin.
            seller = sellerRepository.findByUserIdAndTenantId(authorId, tenantId)
                    .filter(s -> isSellerEligibleForUnit(s, unitId))
                    .orElseGet(() -> roundRobinService.assignNextSeller(tenantId, unitId));
        } else {
            seller = roundRobinService.assignNextSeller(tenantId, unitId);
        }

        // Build and save quotation
        Quotation quotation = Quotation.builder()
                .tenant(tenant)
                .unit(unit)
                .customer(findCustomerOrThrow(customerResponse.id(), tenantId))
                .vehicle(vehicle)
                .seller(seller)
                .monthlyFee(pricing.monthlyFee())
                .adhesionFee(pricing.adhesionFee())
                .adhesionFeeDiscounted(pricing.adhesionFeeDiscounted())
                .participationAmount(pricing.participationAmount())
                .participationRate(pricing.participationRate())
                .adhesionDiscount(pricing.adhesionDiscount())
                .fipeValue(request.fipeValue())
                .notes(request.notes())
                .expiresAt(OffsetDateTime.now().plusDays(EXPIRATION_DAYS))
                .source(origin.source())
                .utmSource(origin.utmSource())
                .utmMedium(origin.utmMedium())
                .utmCampaign(origin.utmCampaign())
                .utmContent(origin.utmContent())
                .utmTerm(origin.utmTerm())
                .build();
        quotation = quotationRepository.save(quotation);

        // Avisa o vendedor que o round-robin acabou de escolher. Publicado DENTRO da transação e
        // consumido em AFTER_COMMIT: cotação que der rollback não gera notificação fantasma.
        // Os campos vão materializados porque o listener é @Async e roda fora da transação
        // (open-in-view=false) — tocar em LAZY de lá estouraria LazyInitializationException.
        eventPublisher.publishEvent(new QuotationCreatedEvent(
                quotation.getId(),
                vehicle.getPlate(),
                customerResponse.name(),
                customerResponse.phone(),
                quotation.getMonthlyFee(),
                seller.getId(),
                seller.getUser().getFullName(),
                seller.getUser().getEmail(),
                seller.getUser().getPhone(),
                seller.isNotifyEmail(),
                seller.isNotifyWhatsapp(),
                quotation.getSource(),
                tenantId,
                unitId));

        // Record customer interaction (skip for public/anonymous quotations)
        if (authorId != null) {
            CreateCustomerInteractionRequest interactionRequest = new CreateCustomerInteractionRequest(
                    InteractionType.COTACAO, null, "Cotação criada", null
            );
            interactionService.create(unitId, customerResponse.id(), authorId, interactionRequest);
        }

        return toResponse(quotation);
    }

    @Transactional(readOnly = true)
    public Page<QuotationResponse> list(QuotationStatus status, UUID sellerId,
                                         DataScope scope, Pageable pageable) {
        Specification<Quotation> spec = DataScopeSpecs.inUnit(scope.unitId());

        if (scope.isSellerScoped()) {
            UUID resolvedSellerId = scope.sellerId();
            spec = spec.and(DataScopeSpecs.ownedBySeller(resolvedSellerId));
        } else if (sellerId != null) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(sellerId));
        }

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }

        return quotationRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public QuotationResponse getById(UUID quotationId, DataScope scope) {
        return toResponse(findQuotationScopedOrThrow(quotationId, scope));
    }

    @Transactional
    public QuotationResponse updateStatus(UUID quotationId,
                                          UpdateQuotationStatusRequest request, DataScope scope) {
        Quotation quotation = findQuotationScopedOrThrow(quotationId, scope);

        // Cotação vencida não pode avançar (aprovar/converter): o preço foi calculado sobre um FIPE que
        // pode estar defasado (regra de negócio: expira em 7 dias). Rejeitar/manter status é permitido.
        boolean advancing = request.status() == QuotationStatus.APPROVED
                || request.status() == QuotationStatus.CONVERTED;
        if (advancing && quotation.getExpiresAt() != null
                && quotation.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new IllegalArgumentException("Cotação expirada; não pode ser aprovada ou convertida");
        }

        validateStatusTransition(quotation.getStatus(), request.status());

        if (request.status() == QuotationStatus.REJECTED) {
            if (request.rejectionReason() == null || request.rejectionReason().isBlank()) {
                throw new IllegalArgumentException("Motivo da rejeição é obrigatório");
            }
            quotation.setRejectionReason(request.rejectionReason());
        }

        QuotationStatus oldStatus = quotation.getStatus();
        quotation.setStatus(request.status());
        quotation = quotationRepository.save(quotation);

        // A criação do contrato no CONVERTED é um efeito colateral tratado por ContractCreationListener
        // (síncrono, no módulo contract) — não acopla aqui, eliminando a dependência quotation→contract.
        eventPublisher.publishEvent(new QuotationStatusChangedEvent(
                quotation.getId(),
                quotation.getVehicle().getPlate(),
                quotation.getCustomer().getId(),
                quotation.getCustomer().getName(),
                quotation.getCustomer().getEmail(),
                quotation.getCustomer().getPhone(),
                oldStatus,
                request.status(),
                quotation.getTenant().getId(),
                quotation.getUnit().getId(),
                // Materializado aqui, dentro da transação: o listener de notificação é @Async e, com
                // open-in-view=false, tocar vehicle/seller do outro lado estouraria.
                VehicleDescriptions.describe(quotation.getVehicle()),
                quotation.getMonthlyFee(),
                quotation.getAdhesionFeeDiscounted(),
                quotation.getParticipationAmount(),
                quotation.getParticipationRate(),
                quotation.getExpiresAt(),
                quotation.getSeller() != null ? quotation.getSeller().getUser().getFullName() : null));

        return toResponse(quotation);
    }

    // --- Private helpers ---

    /** Vendedor elegível para receber a cotação nesta unidade: ativo e vinculado à unidade. */
    /**
     * O preço da cotação é decidido aqui, para os três canais (painel, landing, WhatsApp Flows).
     *
     * <ul>
     *   <li><b>Participação:</b> sempre FIPE × taxa do tenant, e o desconto do tenant sempre aplicado
     *       sobre a adesão — nunca do corpo. Antes, o painel gravava o preço que o front mandasse — um
     *       SELLER conseguia zerar a adesão, e o financeiro cobrava isso.</li>
     *   <li><b>Com regra</b> para unidade + categoria + FIPE: mensalidade e adesão da regra; o que
     *       vier no corpo é ignorado.</li>
     *   <li><b>Sem regra:</b> só gestão ({@code manualPricingAllowed}) informa mensalidade e adesão — é o
     *       fallback do painel quando o lookup de placa falha. Landing e WhatsApp sempre têm regra (o
     *       lookup já exigiu), então para eles a falta de regra é erro.</li>
     * </ul>
     *
     * <p>O {@code fipeValue} continua vindo do corpo (decisão D4 do plano de precificação).
     */
    private PricingCalculationResult resolvePricing(UUID tenantId, UUID unitId,
                                                    CreateQuotationRequest request,
                                                    boolean manualPricingAllowed) {
        Optional<PricingRule> rule = pricingRuleService.findMatchingRule(
                unitId, request.category(), request.fipeValue());
        if (rule.isPresent()) {
            return pricingRuleService.calculatePricing(tenantId, rule.get(), request.fipeValue());
        }
        if (!manualPricingAllowed) {
            throw new IllegalArgumentException(
                    "Nenhuma regra de preço para esta categoria e valor FIPE. Peça a um gestor para "
                            + "cadastrar a regra ou criar a cotação com preço manual.");
        }
        if (request.monthlyFee() == null) {
            throw new IllegalArgumentException(
                    "Sem regra de preço para esta categoria e valor FIPE: informe a mensalidade");
        }
        return pricingRuleService.calculatePricing(
                tenantId, request.monthlyFee(), request.adhesionFee(), request.fipeValue());
    }

    private boolean isSellerEligibleForUnit(Seller seller, UUID unitId) {
        return seller.getStatus() == SellerStatus.ACTIVE
                && sellerUnitAssignmentRepository.existsBySellerIdAndUnitId(seller.getId(), unitId);
    }

    private void validateStatusTransition(QuotationStatus current, QuotationStatus target) {
        boolean valid = switch (current) {
            case PENDING -> target == QuotationStatus.APPROVED || target == QuotationStatus.REJECTED;
            case APPROVED -> target == QuotationStatus.CONVERTED;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + current + " to " + target);
        }
    }


    private Quotation findQuotationOrThrow(UUID quotationId, UUID unitId) {
        return quotationRepository.findByIdAndUnitId(quotationId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Quotation not found"));
    }

    /**
     * Carrega a cotação escopada por unidade e — quando o usuário é SELLER — restrita aos próprios
     * registros (`ownedBySeller`), como em {@code getById}. Impede que um SELLER
     * aprove/rejeite/converta cotação de outro vendedor da mesma unidade.
     */
    private Quotation findQuotationScopedOrThrow(UUID quotationId, DataScope scope) {
        Specification<Quotation> spec = DataScopeSpecs.<Quotation>inUnit(scope.unitId())
                .and(DataScopeSpecs.hasId(quotationId));

        if (scope.isSellerScoped()) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(scope.sellerId()));
        }

        return quotationRepository.findOne(spec)
                .orElseThrow(() -> new EntityNotFoundException("Quotation not found"));
    }

    // Escopo por TENANT: o associado é único por operadora (findOrCreateByEmail pode devolver um
    // customer de outra unidade do mesmo tenant); buscá-lo por unidade quebraria a cotação nesse caso.
    private Customer findCustomerOrThrow(UUID customerId, UUID tenantId) {
        return customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
    }

    private Tenant findTenantOrThrow(UUID tenantId) {
        return tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
    }

    private Unit findUnitOrThrow(UUID unitId, UUID tenantId) {
        return unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));
    }

    private QuotationResponse toResponse(Quotation q) {
        return new QuotationResponse(
                q.getId(),
                q.getStatus(),
                new CustomerSummary(
                        q.getCustomer().getId(),
                        q.getCustomer().getName(),
                        q.getCustomer().getEmail(),
                        q.getCustomer().getPhone()
                ),
                new VehicleSummary(
                        q.getVehicle().getPlate(),
                        q.getVehicle().getBrand(),
                        q.getVehicle().getModel(),
                        q.getVehicle().getYear(),
                        q.getVehicle().getFipeValue(),
                        q.getVehicle().getFipeCode(),
                        q.getVehicle().getCategory()
                ),
                new PricingSummary(
                        q.getMonthlyFee(),
                        q.getAdhesionFee(),
                        q.getAdhesionFeeDiscounted(),
                        q.getParticipationAmount(),
                        q.getParticipationRate(),
                        q.getAdhesionDiscount()
                ),
                new SellerSummary(
                        q.getSeller().getId(),
                        q.getSeller().getUser().getFullName()
                ),
                new OriginSummary(
                        q.getSource(), q.getUtmSource(), q.getUtmMedium(),
                        q.getUtmCampaign(), q.getUtmContent(), q.getUtmTerm()
                ),
                q.getNotes(),
                q.getRejectionReason(),
                q.getExpiresAt(),
                q.getCreatedAt()
        );
    }

    /**
     * De onde veio o consentimento de WhatsApp, derivado do <b>ponto de entrada</b> da cotação.
     *
     * <p>Mesma lógica do {@code source}: quem sabe a origem é o endpoint que atendeu, não o payload.
     * Landing e WhatsApp Flows são o próprio associado marcando a caixa ({@code FUNIL_PUBLICO});
     * cotação digitada no painel é a operadora declarando um consentimento colhido fora do sistema
     * ({@code ADMIN}) — e a distinção importa porque é ela que a Meta e a ANPD perguntam.
     */
    private static ConsentSource consentSourceOf(TrafficOrigin origin) {
        return origin != null && origin.source() == QuotationSource.MANUAL
                ? ConsentSource.ADMIN
                : ConsentSource.FUNIL_PUBLICO;
    }
}
