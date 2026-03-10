package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.SellerWithGoalResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.SellerWithGoalResponse.GoalResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.SetSellerGoalRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerGoal;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerGoalRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class SellerGoalService {

    private final SellerGoalRepository sellerGoalRepository;
    private final SellerRepository sellerRepository;
    private final TenantRepository tenantRepository;

    @Transactional(readOnly = true)
    public List<SellerWithGoalResponse> listSellersWithGoals(UUID tenantId, int month, int year) {
        findTenantOrThrow(tenantId);

        List<Seller> sellers = sellerRepository.findAllByTenantIdAndStatus(tenantId, SellerStatus.ACTIVE);
        return buildSellersWithGoals(sellers, tenantId, month, year);
    }

    @Transactional(readOnly = true)
    public List<SellerWithGoalResponse> listSellersWithGoalsByUnit(UUID tenantId, UUID unitId, int month, int year) {
        List<Seller> sellers = sellerRepository.findAllByTenantIdAndUnitIdAndStatus(tenantId, unitId, SellerStatus.ACTIVE);
        return buildSellersWithGoals(sellers, tenantId, month, year);
    }

    private List<SellerWithGoalResponse> buildSellersWithGoals(List<Seller> sellers, UUID tenantId, int month, int year) {
        List<SellerGoal> goals = sellerGoalRepository.findAllByTenantIdAndMonthAndYear(tenantId, month, year);

        Map<UUID, SellerGoal> goalBySellerId = goals.stream()
                .collect(Collectors.toMap(g -> g.getSeller().getId(), Function.identity()));

        return sellers.stream()
                .map(seller -> {
                    SellerGoal goal = goalBySellerId.get(seller.getId());
                    return toResponse(seller, goal);
                })
                .toList();
    }

    @Transactional
    public SellerWithGoalResponse setGoal(UUID tenantId, SetSellerGoalRequest request) {
        Seller seller = sellerRepository.findByIdAndTenantId(request.sellerId(), tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Seller not found"));

        SellerGoal goal = sellerGoalRepository
                .findBySellerIdAndMonthAndYear(seller.getId(), request.month(), request.year())
                .orElseGet(() -> SellerGoal.builder()
                        .seller(seller)
                        .tenantId(tenantId)
                        .month(request.month())
                        .year(request.year())
                        .build());

        goal.setTargetAccepted(request.targetAccepted());
        goal = sellerGoalRepository.save(goal);

        return toResponse(seller, goal);
    }

    @Transactional
    public void deleteGoal(UUID tenantId, UUID goalId) {
        SellerGoal goal = sellerGoalRepository.findByIdAndTenantId(goalId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Goal not found"));
        sellerGoalRepository.delete(goal);
    }

    // --- Private helpers ---

    private void findTenantOrThrow(UUID tenantId) {
        tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
    }

    private SellerWithGoalResponse toResponse(Seller seller, SellerGoal goal) {
        GoalResponse goalResponse = goal != null
                ? new GoalResponse(goal.getId(), goal.getTargetAccepted(), goal.getMonth(), goal.getYear())
                : null;

        return new SellerWithGoalResponse(
                seller.getId(),
                seller.getUser().getFullName(),
                seller.getUser().getEmail(),
                seller.getStatus(),
                goalResponse
        );
    }
}
