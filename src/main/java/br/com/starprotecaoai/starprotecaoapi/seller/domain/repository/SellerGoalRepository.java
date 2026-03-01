package br.com.starprotecaoai.starprotecaoapi.seller.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerGoal;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SellerGoalRepository extends JpaRepository<SellerGoal, UUID> {

    Optional<SellerGoal> findBySellerIdAndMonthAndYear(UUID sellerId, int month, int year);

    List<SellerGoal> findAllByTenantIdAndMonthAndYear(UUID tenantId, int month, int year);

    Optional<SellerGoal> findByIdAndTenantId(UUID id, UUID tenantId);
}
