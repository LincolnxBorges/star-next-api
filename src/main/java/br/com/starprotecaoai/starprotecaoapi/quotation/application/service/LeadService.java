package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CaptureLeadRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.LeadResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.LeadResponse.*;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateLeadStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Lead;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadCapturedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.LeadRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Leitura e atendimento dos leads no painel. A <b>criação</b> não mora aqui: lead nasce da landing
 * (ver {@code PublicQuotationService}), nunca é digitado à mão pelo vendedor.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class LeadService {

    private final LeadRepository leadRepository;
    private final SellerRepository sellerRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    private final RoundRobinService roundRobinService;
    private final ApplicationEventPublisher eventPublisher;

    /**
     * Captura o contato quando o funil público não conseguiu cotar. Chamado só pelo
     * {@code PublicQuotationService} — não há endpoint que crie lead.
     *
     * <p>O vendedor sai do round-robin, mas <b>a falta dele não aborta a captura</b>: perder o contato
     * porque a fila está vazia é exatamente o desperdício que esta feature existe para evitar. Lead sem
     * vendedor aparece no painel para qualquer um da unidade atender.
     *
     * <p>⚠️ A fila é <b>consultada antes</b>, e não deixamos {@code assignNextSeller} lançar para depois
     * capturar a exceção. {@code RoundRobinService.assignNextSeller} é {@code @Transactional} e participa
     * <em>desta mesma</em> transação; quando um método participante lança, o interceptador marca a
     * transação como {@code rollback-only}. O {@code catch} pareceria funcionar — o código seguiria, o
     * lead seria "salvo" — e só no commit viria {@code UnexpectedRollbackException}: o visitante levaria
     * um 500 e o contato seria perdido de todo jeito. Perguntar antes evita a exceção em vez de tentar
     * absorvê-la.
     */
    @Transactional
    public Lead capture(UUID tenantId, UUID unitId, CaptureLeadRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        // Só a pergunta "a fila está vazia?" mora aqui; a política de quem é o próximo continua inteira
        // no RoundRobinService.
        Seller seller = null;
        if (!sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId).isEmpty()) {
            seller = roundRobinService.assignNextSeller(tenantId, unitId);
        } else {
            log.warn("Unidade {} sem vendedor na fila do round-robin; lead capturado sem atribuição", unitId);
        }

        VehicleResponse vehicle = request.vehicle();
        Lead lead = Lead.builder()
                .tenant(tenant)
                .unit(unit)
                .seller(seller)
                .customerName(request.customerName())
                .customerPhone(request.customerPhone())
                .customerEmail(request.customerEmail())
                .cep(request.cep())
                .street(request.street())
                .number(request.number())
                .complement(request.complement())
                .neighborhood(request.neighborhood())
                .city(request.city())
                .state(request.state())
                .plate(request.plate())
                .lookupError(request.lookupError())
                // Só OVER_LIMIT e FIPE_NOT_FOUND chegam com veículo resolvido.
                .brand(vehicle != null ? vehicle.brand() : null)
                .model(vehicle != null ? vehicle.model() : null)
                .year(vehicle != null ? vehicle.year() : null)
                .fipeValue(vehicle != null ? vehicle.fipeValue() : null)
                .fipeCode(vehicle != null ? vehicle.fipeCode() : null)
                .status(LeadStatus.NOVO)
                .source(request.origin().source())
                .utmSource(request.origin().utmSource())
                .utmMedium(request.origin().utmMedium())
                .utmCampaign(request.origin().utmCampaign())
                .utmContent(request.origin().utmContent())
                .utmTerm(request.origin().utmTerm())
                .build();

        lead = leadRepository.save(lead);

        // Mesmo raciocínio da cotação: publicado dentro da transação, consumido em AFTER_COMMIT.
        // Sem vendedor na fila não há a quem avisar — o listener trata o sellerId nulo.
        eventPublisher.publishEvent(new LeadCapturedEvent(
                lead.getId(),
                lead.getPlate(),
                lead.getCustomerName(),
                lead.getCustomerPhone(),
                lead.getLookupError(),
                seller != null ? seller.getId() : null,
                seller != null ? seller.getUser().getFullName() : null,
                seller != null ? seller.getUser().getEmail() : null,
                seller != null ? seller.getUser().getPhone() : null,
                seller != null && seller.isNotifyEmail(),
                seller != null && seller.isNotifyWhatsapp(),
                lead.getSource(),
                tenantId,
                unitId));

        return lead;
    }

    @Transactional(readOnly = true)
    public Page<LeadResponse> list(UUID unitId, LeadStatus status, UUID sellerId,
                                   CustomUserDetails userDetails, Pageable pageable) {
        Specification<Lead> spec = DataScopeSpecs.inUnit(unitId);

        // SELLER só enxerga os próprios leads — o filtro explícito por sellerId não pode ampliar isso.
        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerIdOrThrow(userDetails)));
        } else if (sellerId != null) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(sellerId));
        }

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }

        return leadRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public LeadResponse getById(UUID unitId, UUID leadId, CustomUserDetails userDetails) {
        return toResponse(findLeadScopedOrThrow(leadId, unitId, userDetails));
    }

    @Transactional
    public LeadResponse updateStatus(UUID unitId, UUID leadId,
                                     UpdateLeadStatusRequest request, CustomUserDetails userDetails) {
        Lead lead = findLeadScopedOrThrow(leadId, unitId, userDetails);

        validateStatusTransition(lead.getStatus(), request.status());

        // Campo condicional da transição, no padrão do rejectionReason da Quotation: descartar sem
        // dizer por quê transforma a lista em um cemitério sem diagnóstico.
        if (request.status() == LeadStatus.DESCARTADO) {
            if (request.discardReason() == null || request.discardReason().isBlank()) {
                throw new IllegalArgumentException("Motivo do descarte é obrigatório");
            }
            lead.setDiscardReason(request.discardReason());
        }

        LeadStatus oldStatus = lead.getStatus();
        lead.setStatus(request.status());
        lead = leadRepository.save(lead);

        // Dados do vendedor materializados AQUI, dentro da transação: o listener de notificação é
        // @Async e, com open-in-view=false, carregar Seller -> User do outro lado estouraria.
        Seller seller = lead.getSeller();
        eventPublisher.publishEvent(new LeadStatusChangedEvent(
                lead.getId(),
                lead.getPlate(),
                lead.getCustomerName(),
                lead.getCustomerEmail(),
                lead.getCustomerPhone(),
                oldStatus,
                request.status(),
                lead.getTenant().getId(),
                lead.getUnit().getId(),
                seller != null ? seller.getId() : null,
                seller != null ? seller.getUser().getId() : null,
                seller != null ? seller.getUser().getFullName() : null,
                seller != null ? seller.getUser().getEmail() : null,
                seller != null ? seller.getUser().getPhone() : null,
                seller != null && seller.isNotifyEmail(),
                seller != null && seller.isNotifyWhatsapp(),
                userDetails != null ? userDetails.getUserId() : null));

        return toResponse(lead);
    }

    // --- Private helpers ---

    /**
     * <pre>
     * NOVO       → EM_CONTATO, CONVERTIDO, DESCARTADO
     * EM_CONTATO → CONVERTIDO, DESCARTADO
     * CONVERTIDO / DESCARTADO → terminais
     * </pre>
     * {@code NOVO → CONVERTIDO} direto é permitido de propósito — quem fecha no primeiro contato não
     * deveria ser obrigado a um clique intermediário.
     */
    private void validateStatusTransition(LeadStatus current, LeadStatus target) {
        boolean valid = switch (current) {
            case NOVO -> target == LeadStatus.EM_CONTATO
                    || target == LeadStatus.CONVERTIDO
                    || target == LeadStatus.DESCARTADO;
            case EM_CONTATO -> target == LeadStatus.CONVERTIDO || target == LeadStatus.DESCARTADO;
            case CONVERTIDO, DESCARTADO -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + current + " to " + target);
        }
    }

    /**
     * Carrega o lead escopado por unidade e — quando o usuário é SELLER — restrito aos próprios
     * registros, como em {@code QuotationService.findQuotationScopedOrThrow}. Impede que um vendedor
     * marque como convertido ou descarte o lead de outro vendedor da mesma unidade.
     */
    private Lead findLeadScopedOrThrow(UUID leadId, UUID unitId, CustomUserDetails userDetails) {
        Specification<Lead> spec = DataScopeSpecs.<Lead>inUnit(unitId)
                .and(DataScopeSpecs.hasId(leadId));

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerIdOrThrow(userDetails)));
        }

        return leadRepository.findOne(spec)
                .orElseThrow(() -> new EntityNotFoundException("Lead not found"));
    }

    private UUID resolveSellerIdOrThrow(CustomUserDetails userDetails) {
        return sellerRepository.findByUserIdAndTenantId(userDetails.getUserId(), userDetails.getTenantId())
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }

    private LeadResponse toResponse(Lead lead) {
        Seller seller = lead.getSeller();
        return new LeadResponse(
                lead.getId(),
                lead.getStatus(),
                lead.getLookupError(),
                lead.getPlate(),
                new ContactSummary(lead.getCustomerName(), lead.getCustomerEmail(), lead.getCustomerPhone()),
                new AddressSummary(lead.getCep(), lead.getStreet(), lead.getNumber(),
                        lead.getComplement(), lead.getNeighborhood(), lead.getCity(), lead.getState()),
                // Veículo só existe quando o lookup chegou a resolvê-lo (OVER_LIMIT / FIPE_NOT_FOUND).
                lead.getBrand() != null
                        ? new VehicleSummary(lead.getBrand(), lead.getModel(), lead.getYear(),
                                lead.getFipeValue(), lead.getFipeCode())
                        : null,
                // Unidade sem vendedor na fila do round-robin captura o lead mesmo assim.
                seller != null
                        ? new SellerSummary(seller.getId(), seller.getUser().getFullName())
                        : null,
                new OriginSummary(
                        lead.getSource(), lead.getUtmSource(), lead.getUtmMedium(),
                        lead.getUtmCampaign(), lead.getUtmContent(), lead.getUtmTerm()
                ),
                lead.getDiscardReason(),
                lead.getCreatedAt()
        );
    }
}
