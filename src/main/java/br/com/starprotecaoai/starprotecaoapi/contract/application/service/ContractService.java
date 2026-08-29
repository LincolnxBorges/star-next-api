package br.com.starprotecaoai.starprotecaoapi.contract.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.ContractResponse;
import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.ContractResponse.*;
import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.UpdateContractStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.Year;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ContractService {

    private final ContractRepository contractRepository;
    private final NumberSequenceRepository numberSequenceRepository;
    private final SellerRepository sellerRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public Contract createFromQuotation(Quotation quotation) {
        if (contractRepository.existsByQuotationId(quotation.getId())) {
            throw new IllegalStateException("Contract already exists for this quotation");
        }

        String contractNumber = generateContractNumber(quotation.getTenant().getId());

        Contract contract = Contract.builder()
                .tenant(quotation.getTenant())
                .unit(quotation.getUnit())
                .quotation(quotation)
                .customer(quotation.getCustomer())
                .vehicle(quotation.getVehicle())
                .seller(quotation.getSeller())
                .contractNumber(contractNumber)
                .startedAt(OffsetDateTime.now())
                .build();

        Contract saved = contractRepository.save(contract);

        // Nasce ACTIVE e não passa por updateStatus, então publica um evento próprio de criação.
        // DOIS consumidores, em fases diferentes: o financeiro é síncrono (adesão + 1ª mensalidade são
        // dado de domínio e precisam ser atômicos com a conversão) e as boas-vindas ao associado são
        // @Async AFTER_COMMIT. Por isso o evento leva os IDs *e* os dados materializados: aqui dentro
        // da transação tudo está carregado; do outro lado, na thread assíncrona, LAZY estouraria.
        eventPublisher.publishEvent(new ContractCreatedEvent(
                saved.getId(),
                saved.getTenant().getId(),
                saved.getUnit().getId(),
                saved.getContractNumber(),
                saved.getCustomer().getId(),
                saved.getCustomer().getName(),
                saved.getCustomer().getEmail(),
                saved.getCustomer().getPhone(),
                saved.getVehicle().getPlate(),
                quotation.getMonthlyFee(),
                saved.getStartedAt()));

        return saved;
    }

    @Transactional(readOnly = true)
    public Page<ContractResponse> list(UUID unitId, ContractStatus status, UUID customerId,
                                        CustomUserDetails userDetails, Pageable pageable) {
        Specification<Contract> spec = DataScopeSpecs.inUnit(unitId);

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerIdOrThrow(userDetails)));
        }

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }
        if (customerId != null) {
            spec = spec.and(DataScopeSpecs.withCustomerId(customerId));
        }

        return contractRepository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public ContractResponse getById(UUID unitId, UUID contractId, CustomUserDetails userDetails) {
        Specification<Contract> spec = DataScopeSpecs.<Contract>inUnit(unitId)
                .and(DataScopeSpecs.hasId(contractId));

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerIdOrThrow(userDetails)));
        }

        Contract contract = contractRepository.findOne(spec)
                .orElseThrow(() -> new EntityNotFoundException("Contract not found"));
        return toResponse(contract);
    }

    @Transactional
    public ContractResponse updateStatus(UUID unitId, UUID contractId, UpdateContractStatusRequest request) {
        Contract contract = findContractOrThrow(contractId, unitId);
        ContractStatus oldStatus = contract.getStatus();

        validateStatusTransition(contract.getStatus(), request.status());

        switch (request.status()) {
            case SUSPENDED -> {
                if (request.reason() == null || request.reason().isBlank()) {
                    throw new IllegalArgumentException("Motivo é obrigatório ao suspender um contrato");
                }
                contract.setSuspendedAt(OffsetDateTime.now());
                contract.setSuspensionReason(request.reason());
            }
            case CANCELLED -> {
                if (request.reason() == null || request.reason().isBlank()) {
                    throw new IllegalArgumentException("Motivo é obrigatório ao cancelar um contrato");
                }
                contract.setCancelledAt(OffsetDateTime.now());
                contract.setCancellationReason(request.reason());
            }
            case ACTIVE -> {
                contract.setSuspendedAt(null);
                contract.setSuspensionReason(null);
            }
        }

        contract.setStatus(request.status());
        contract = contractRepository.save(contract);

        eventPublisher.publishEvent(new ContractStatusChangedEvent(
                contract.getId(),
                contract.getContractNumber(),
                contract.getCustomer().getId(),
                contract.getCustomer().getName(),
                contract.getCustomer().getEmail(),
                contract.getCustomer().getPhone(),
                oldStatus,
                request.status(),
                contract.getTenant().getId(),
                contract.getUnit().getId()));

        return toResponse(contract);
    }

    // --- Private helpers ---

    private String generateContractNumber(UUID tenantId) {
        int year = Year.now().getValue();
        long sequence = numberSequenceRepository.nextValue(tenantId, "CONTRACT", year);
        return String.format("%d-%04d", year, sequence);
    }

    private void validateStatusTransition(ContractStatus current, ContractStatus target) {
        boolean valid = switch (current) {
            case ACTIVE -> target == ContractStatus.SUSPENDED || target == ContractStatus.CANCELLED;
            case SUSPENDED -> target == ContractStatus.ACTIVE || target == ContractStatus.CANCELLED;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + current + " to " + target);
        }
    }

    private UUID resolveSellerIdOrThrow(CustomUserDetails userDetails) {
        return sellerRepository.findByUserIdAndTenantId(userDetails.getUserId(), userDetails.getTenantId())
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }

    private Contract findContractOrThrow(UUID contractId, UUID unitId) {
        return contractRepository.findByIdAndUnitId(contractId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Contract not found"));
    }

    private ContractResponse toResponse(Contract c) {
        Quotation q = c.getQuotation();

        return new ContractResponse(
                c.getId(),
                c.getContractNumber(),
                c.getStatus(),
                new CustomerSummary(
                        c.getCustomer().getId(),
                        c.getCustomer().getName(),
                        c.getCustomer().getEmail(),
                        c.getCustomer().getPhone(),
                        c.getCustomer().getCpf()
                ),
                new VehicleSummary(
                        c.getVehicle().getPlate(),
                        c.getVehicle().getBrand(),
                        c.getVehicle().getModel(),
                        c.getVehicle().getYear(),
                        c.getVehicle().getFipeValue(),
                        c.getVehicle().getFipeCode(),
                        c.getVehicle().getCategory()
                ),
                new PricingSummary(
                        q.getMonthlyFee(),
                        q.getParticipationQuota(),
                        q.getAdesao(),
                        q.getAdesaoComDesconto()
                ),
                new SellerSummary(
                        c.getSeller().getId(),
                        c.getSeller().getUser().getFullName()
                ),
                q.getId(),
                c.getStartedAt(),
                c.getSuspendedAt(),
                c.getSuspensionReason(),
                c.getCancelledAt(),
                c.getCancellationReason(),
                c.getCreatedAt()
        );
    }
}
