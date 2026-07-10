package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ReorderQueueRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.ConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.QueueEntry;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.UpdateRoundRobinConfigRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.RoundRobinConfig;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.RoundRobinConfigRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoundRobinService {

    private final RoundRobinConfigRepository roundRobinConfigRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    private final SellerRepository sellerRepository;
    private final UnitRepository unitRepository;
    private final QuotationRepository quotationRepository;

    @Transactional
    public RoundRobinConfigResponse getConfigWithQueue(UUID tenantId, UUID unitId) {
        findUnitOrThrow(unitId, tenantId);

        RoundRobinConfig config = getOrCreateConfig(tenantId, unitId);

        List<SellerUnitAssignment> queueAssignments = sellerUnitAssignmentRepository.findActiveWithPositionOrdered(unitId);
        List<SellerUnitAssignment> roundRobinOrder = sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId);
        UUID nextSellerId = roundRobinOrder.isEmpty() ? null : roundRobinOrder.getFirst().getSeller().getId();

        List<QueueEntry> queue = queueAssignments.stream()
                .map(a -> new QueueEntry(
                        a.getSeller().getId(),
                        a.getSeller().getUser().getFullName(),
                        a.getRoundRobinPosition(),
                        a.getSeller().getId().equals(nextSellerId)
                ))
                .toList();

        return new RoundRobinConfigResponse(toConfigResponse(config), queue);
    }

    @Transactional
    public RoundRobinConfigResponse updateConfig(UUID tenantId, UUID unitId, UpdateRoundRobinConfigRequest request) {
        findUnitOrThrow(unitId, tenantId);

        RoundRobinConfig config = getOrCreateConfig(tenantId, unitId);

        if (request.method() != null) config.setMethod(request.method());
        if (request.pendingLeadLimit() != null) config.setPendingLeadLimit(request.pendingLeadLimit());
        if (request.skipOverloaded() != null) config.setSkipOverloaded(request.skipOverloaded());
        if (request.notifyWhenAllOverloaded() != null) config.setNotifyWhenAllOverloaded(request.notifyWhenAllOverloaded());

        roundRobinConfigRepository.save(config);

        return getConfigWithQueue(tenantId, unitId);
    }

    @Transactional
    public RoundRobinConfigResponse reorderQueue(UUID tenantId, UUID unitId, ReorderQueueRequest request) {
        findUnitOrThrow(unitId, tenantId);

        List<UUID> sellerIds = request.sellerIds();
        for (int i = 0; i < sellerIds.size(); i++) {
            SellerUnitAssignment assignment = sellerUnitAssignmentRepository
                    .findBySellerIdAndUnitId(sellerIds.get(i), unitId)
                    .orElseThrow(() -> new EntityNotFoundException("Seller not assigned to this unit"));
            assignment.setRoundRobinPosition(i + 1);
            sellerUnitAssignmentRepository.save(assignment);
        }

        return getConfigWithQueue(tenantId, unitId);
    }

    @Transactional
    public RoundRobinConfigResponse resetQueue(UUID tenantId, UUID unitId) {
        findUnitOrThrow(unitId, tenantId);

        List<SellerUnitAssignment> assignments = sellerUnitAssignmentRepository.findActiveWithPositionOrdered(unitId);

        assignments.sort(Comparator.comparing(a -> a.getSeller().getUser().getFullName().toLowerCase()));

        for (int i = 0; i < assignments.size(); i++) {
            assignments.get(i).setRoundRobinPosition(i + 1);
            sellerUnitAssignmentRepository.save(assignments.get(i));
        }

        return getConfigWithQueue(tenantId, unitId);
    }

    @Transactional
    public Seller assignNextSeller(UUID tenantId, UUID unitId) {
        findUnitOrThrow(unitId, tenantId);

        RoundRobinConfig config = roundRobinConfigRepository.findByUnitId(unitId).orElse(null);
        Integer pendingLimit = config != null ? config.getPendingLeadLimit() : null;
        boolean skipOverloaded = config != null && config.isSkipOverloaded();

        List<SellerUnitAssignment> roundRobinOrder =
                sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId);

        if (roundRobinOrder.isEmpty()) {
            throw new EntityNotFoundException("No active sellers in round-robin queue for this unit");
        }

        Seller selectedSeller = null;
        for (SellerUnitAssignment assignment : roundRobinOrder) {
            Seller candidate = assignment.getSeller();
            if (skipOverloaded && pendingLimit != null) {
                long pendingCount = quotationRepository.countByUnitIdAndSellerIdAndStatus(
                        unitId, candidate.getId(), QuotationStatus.PENDING);
                if (pendingCount >= pendingLimit) continue;
            }
            selectedSeller = candidate;
            break;
        }

        if (selectedSeller == null) {
            selectedSeller = roundRobinOrder.getFirst().getSeller();
        }

        selectedSeller.setLastAssignmentAt(OffsetDateTime.now());
        selectedSeller.setAssignmentCount(selectedSeller.getAssignmentCount() + 1);
        sellerRepository.save(selectedSeller);

        return selectedSeller;
    }

    // --- Private helpers ---

    private Unit findUnitOrThrow(UUID unitId, UUID tenantId) {
        return unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
    }

    /**
     * A config de round-robin é conceitualmente sempre existente (tem defaults). Retorna a da unidade,
     * criando-a de forma race-safe se ainda não houver — assim {@code updateConfig} nunca dá 404 por falta
     * de GET prévio e dois primeiros acessos concorrentes na unidade nova não colidem no {@code UNIQUE(unit_id)}.
     */
    private RoundRobinConfig getOrCreateConfig(UUID tenantId, UUID unitId) {
        return roundRobinConfigRepository.findByUnitId(unitId)
                .orElseGet(() -> {
                    roundRobinConfigRepository.insertIfAbsent(tenantId, unitId);
                    return roundRobinConfigRepository.findByUnitId(unitId)
                            .orElseThrow(() -> new IllegalStateException("Falha ao criar configuração de round-robin"));
                });
    }

    private ConfigResponse toConfigResponse(RoundRobinConfig config) {
        return new ConfigResponse(
                config.getId(),
                config.getMethod(),
                config.getPendingLeadLimit(),
                config.isSkipOverloaded(),
                config.isNotifyWhenAllOverloaded()
        );
    }
}
