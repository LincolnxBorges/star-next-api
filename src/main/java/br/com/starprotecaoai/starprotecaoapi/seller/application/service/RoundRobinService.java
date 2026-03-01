package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ReorderQueueRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.ConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.QueueEntry;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.UpdateRoundRobinConfigRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.RoundRobinConfig;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.RoundRobinConfigRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RoundRobinService {

    private final RoundRobinConfigRepository roundRobinConfigRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    private final UnitRepository unitRepository;

    @Transactional
    public RoundRobinConfigResponse getConfigWithQueue(UUID tenantId, UUID unitId) {
        Unit unit = findUnitOrThrow(unitId, tenantId);

        RoundRobinConfig config = roundRobinConfigRepository.findByUnitId(unitId)
                .orElseGet(() -> {
                    RoundRobinConfig newConfig = RoundRobinConfig.builder()
                            .tenantId(tenantId)
                            .unit(unit)
                            .build();
                    return roundRobinConfigRepository.save(newConfig);
                });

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

        RoundRobinConfig config = roundRobinConfigRepository.findByUnitId(unitId)
                .orElseThrow(() -> new EntityNotFoundException("Round-robin config not found"));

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

    // --- Private helpers ---

    private Unit findUnitOrThrow(UUID unitId, UUID tenantId) {
        return unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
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
