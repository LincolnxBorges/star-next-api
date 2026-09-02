package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.CreateFinancialEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialEntryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialEntryResponse.ContractSummary;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialSummaryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.DateRange;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.event.FinancialEntryStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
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

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FinancialEntryService {

    private final FinancialEntryRepository financialEntryRepository;
    private final FinancialPositionService financialPositionService;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final ContractRepository contractRepository;
    private final SellerRepository sellerRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Transactional
    public FinancialEntryResponse create(UUID tenantId, UUID unitId, CreateFinancialEntryRequest request) {
        Tenant tenant = findTenantOrThrow(tenantId);
        Unit unit = findUnitOrThrow(unitId, tenantId);

        Contract contract = null;
        if (request.contractId() != null) {
            contract = contractRepository.findByIdAndUnitId(request.contractId(), unitId)
                    .orElseThrow(() -> new EntityNotFoundException("Contrato não encontrado"));
        }

        FinancialEntry entry = FinancialEntry.builder()
                .tenant(tenant)
                .unit(unit)
                .contract(contract)
                .type(request.type())
                .direction(request.direction())
                .amount(request.amount())
                .dueDate(request.dueDate())
                .description(request.description())
                .build();
        entry = financialEntryRepository.save(entry);

        return toResponse(entry);
    }

    @Transactional(readOnly = true)
    public Page<FinancialEntryResponse> list(UUID unitId, FinancialEntryStatus status, FinancialEntryType type,
                                              FinancialDirection direction, UUID contractId,
                                              CustomUserDetails userDetails, Pageable pageable) {
        Specification<FinancialEntry> spec = DataScopeSpecs.inUnit(unitId);

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySellerViaContract(resolveSellerIdOrThrow(userDetails)));
        }

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }
        if (type != null) {
            spec = spec.and(DataScopeSpecs.withType(type));
        }
        if (direction != null) {
            spec = spec.and(withDirection(direction));
        }
        if (contractId != null) {
            spec = spec.and(DataScopeSpecs.withContractId(contractId));
        }

        return financialEntryRepository.findAll(spec, pageable).map(this::toResponse);
    }

    /**
     * KPIs do painel. A aritmética mora no {@link FinancialPositionService} — aqui só se resolve o
     * escopo do solicitante e se traduz a posição para o DTO da resposta HTTP.
     */
    @Transactional(readOnly = true)
    public FinancialSummaryResponse summary(UUID unitId, OffsetDateTime start, OffsetDateTime end,
                                            CustomUserDetails userDetails) {
        UUID sellerId = "SELLER".equals(userDetails.getRole()) ? resolveSellerIdOrThrow(userDetails) : null;
        FinancialPosition position = financialPositionService.ofUnit(
                unitId, sellerId, new DateRange(start, end));

        return new FinancialSummaryResponse(
                position.totalReceitas(),
                position.totalDespesas(),
                position.saldo(),
                position.aReceber(),
                position.vencido(),
                namedKeys(FinancialEntryStatus.values(), position.byStatus()),
                namedKeys(FinancialDirection.values(), position.byDirection()),
                position.count());
    }

    @Transactional(readOnly = true)
    public FinancialEntryResponse getById(UUID unitId, UUID entryId, CustomUserDetails userDetails) {
        Specification<FinancialEntry> spec = DataScopeSpecs.<FinancialEntry>inUnit(unitId)
                .and(DataScopeSpecs.hasId(entryId));

        if ("SELLER".equals(userDetails.getRole())) {
            spec = spec.and(DataScopeSpecs.ownedBySellerViaContract(resolveSellerIdOrThrow(userDetails)));
        }

        FinancialEntry entry = financialEntryRepository.findOne(spec)
                .orElseThrow(() -> new EntityNotFoundException("Lançamento financeiro não encontrado"));
        return toResponse(entry);
    }

    @Transactional
    public FinancialEntryResponse updateStatus(UUID unitId, UUID entryId, UpdateFinancialEntryStatusRequest request) {
        FinancialEntry entry = findEntryOrThrow(entryId, unitId);

        validateStatusTransition(entry.getStatus(), request.status());

        // Não marcar como VENCIDO um lançamento cujo vencimento ainda é futuro.
        if (request.status() == FinancialEntryStatus.VENCIDO
                && entry.getDueDate() != null && entry.getDueDate().isAfter(OffsetDateTime.now())) {
            throw new IllegalArgumentException("Lançamento ainda não venceu (dueDate no futuro)");
        }

        if (request.status() == FinancialEntryStatus.CANCELADO) {
            if (request.cancellationReason() == null || request.cancellationReason().trim().length() < 10) {
                throw new IllegalArgumentException("Motivo do cancelamento é obrigatório (mínimo 10 caracteres)");
            }
            entry.setCancellationReason(request.cancellationReason());
        }

        if (request.status() == FinancialEntryStatus.PAGO) {
            entry.setPaidAt(OffsetDateTime.now());
        }

        FinancialEntryStatus oldStatus = entry.getStatus();
        entry.setStatus(request.status());
        entry = financialEntryRepository.save(entry);

        eventPublisher.publishEvent(new FinancialEntryStatusChangedEvent(
                entry.getId(),
                entry.getContract() != null ? entry.getContract().getId() : null,
                oldStatus,
                request.status(),
                entry.getTenant().getId(),
                entry.getUnit().getId()));

        return toResponse(entry);
    }

    // --- Private helpers ---

    private void validateStatusTransition(FinancialEntryStatus current, FinancialEntryStatus target) {
        boolean valid = switch (current) {
            case PENDENTE -> target == FinancialEntryStatus.PAGO
                    || target == FinancialEntryStatus.CANCELADO
                    || target == FinancialEntryStatus.VENCIDO;
            // VENCIDO→CANCELADO: contrato do associado cancelado com mensalidade vencida em aberto.
            case VENCIDO -> target == FinancialEntryStatus.PAGO
                    || target == FinancialEntryStatus.CANCELADO;
            default -> false;
        };

        if (!valid) {
            throw new IllegalArgumentException(
                    "Invalid status transition from " + current + " to " + target);
        }
    }

    private static Specification<FinancialEntry> withDirection(FinancialDirection direction) {
        return (root, query, cb) -> cb.equal(root.get("direction"), direction);
    }

    /**
     * Traduz um breakdown de chave-enum para o mapa de chave-String da resposta HTTP, iterando os
     * valores do enum: o {@code LinkedHashMap} preserva essa ordem no JSON, que é a ordem que o painel
     * já recebe hoje.
     */
    private static <E extends Enum<E>> Map<String, BigDecimal> namedKeys(E[] values, Map<E, BigDecimal> byKey) {
        Map<String, BigDecimal> named = new LinkedHashMap<>();
        for (E value : values) {
            named.put(value.name(), byKey.getOrDefault(value, BigDecimal.ZERO));
        }
        return named;
    }

    private UUID resolveSellerIdOrThrow(CustomUserDetails userDetails) {
        return sellerRepository.findByUserIdAndTenantId(userDetails.getUserId(), userDetails.getTenantId())
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }

    private FinancialEntry findEntryOrThrow(UUID entryId, UUID unitId) {
        return financialEntryRepository.findByIdAndUnitId(entryId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Lançamento financeiro não encontrado"));
    }

    private Tenant findTenantOrThrow(UUID tenantId) {
        return tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
    }

    private Unit findUnitOrThrow(UUID unitId, UUID tenantId) {
        return unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));
    }

    private FinancialEntryResponse toResponse(FinancialEntry e) {
        ContractSummary contractSummary = null;
        if (e.getContract() != null) {
            contractSummary = new ContractSummary(
                    e.getContract().getId(),
                    e.getContract().getContractNumber());
        }

        return new FinancialEntryResponse(
                e.getId(),
                e.getType(),
                e.getDirection(),
                e.getStatus(),
                e.getAmount(),
                e.getDueDate(),
                e.getPaidAt(),
                e.getDescription(),
                e.getCancellationReason(),
                contractSummary,
                e.getCreatedAt());
    }
}
