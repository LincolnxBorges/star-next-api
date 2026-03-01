package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ReorderQueueRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.ConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse.QueueEntry;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.UpdateRoundRobinConfigRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.RoundRobinConfig;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.RoundRobinConfigRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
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
    private final SellerRepository sellerRepository;
    private final TenantRepository tenantRepository;

    @Transactional
    public RoundRobinConfigResponse getConfigWithQueue(UUID tenantId) {
        findTenantOrThrow(tenantId);

        RoundRobinConfig config = roundRobinConfigRepository.findByTenantId(tenantId)
                .orElseGet(() -> {
                    RoundRobinConfig newConfig = RoundRobinConfig.builder()
                            .tenantId(tenantId)
                            .build();
                    return roundRobinConfigRepository.save(newConfig);
                });

        List<Seller> queueSellers = sellerRepository.findActiveWithPositionOrdered(tenantId);
        List<Seller> roundRobinOrder = sellerRepository.findActiveInRoundRobinOrder(tenantId);
        UUID nextSellerId = roundRobinOrder.isEmpty() ? null : roundRobinOrder.get(0).getId();

        List<QueueEntry> queue = queueSellers.stream()
                .map(s -> new QueueEntry(
                        s.getId(),
                        s.getUser().getFullName(),
                        s.getRoundRobinPosition(),
                        s.getId().equals(nextSellerId)
                ))
                .toList();

        return new RoundRobinConfigResponse(toConfigResponse(config), queue);
    }

    @Transactional
    public RoundRobinConfigResponse updateConfig(UUID tenantId, UpdateRoundRobinConfigRequest request) {
        findTenantOrThrow(tenantId);

        RoundRobinConfig config = roundRobinConfigRepository.findByTenantId(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Round-robin config not found"));

        if (request.method() != null) config.setMethod(request.method());
        if (request.pendingLeadLimit() != null) config.setPendingLeadLimit(request.pendingLeadLimit());
        if (request.skipOverloaded() != null) config.setSkipOverloaded(request.skipOverloaded());
        if (request.notifyWhenAllOverloaded() != null) config.setNotifyWhenAllOverloaded(request.notifyWhenAllOverloaded());

        config = roundRobinConfigRepository.save(config);

        return getConfigWithQueue(tenantId);
    }

    @Transactional
    public RoundRobinConfigResponse reorderQueue(UUID tenantId, ReorderQueueRequest request) {
        findTenantOrThrow(tenantId);

        List<UUID> sellerIds = request.sellerIds();
        for (int i = 0; i < sellerIds.size(); i++) {
            Seller seller = sellerRepository.findByIdAndTenantId(sellerIds.get(i), tenantId)
                    .orElseThrow(() -> new EntityNotFoundException("Seller not found"));
            seller.setRoundRobinPosition(i + 1);
            sellerRepository.save(seller);
        }

        return getConfigWithQueue(tenantId);
    }

    @Transactional
    public RoundRobinConfigResponse resetQueue(UUID tenantId) {
        findTenantOrThrow(tenantId);

        List<Seller> sellers = sellerRepository.findActiveWithPositionOrdered(tenantId);

        sellers.sort(Comparator.comparing(s -> s.getUser().getFullName().toLowerCase()));

        for (int i = 0; i < sellers.size(); i++) {
            sellers.get(i).setRoundRobinPosition(i + 1);
            sellerRepository.save(sellers.get(i));
        }

        return getConfigWithQueue(tenantId);
    }

    // --- Private helpers ---

    private void findTenantOrThrow(UUID tenantId) {
        tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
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
