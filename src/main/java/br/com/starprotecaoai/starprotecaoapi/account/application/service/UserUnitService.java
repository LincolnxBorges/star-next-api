package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.PricingRuleRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserUnitService {

    private final UserUnitAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;
    private final UnitRepository unitRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final PricingRuleRepository pricingRuleRepository;
    private final SellerRepository sellerRepository;
    private final SellerUnitAssignmentRepository sellerUnitAssignmentRepository;

    @Transactional
    public UnitResponse assign(UUID tenantId, UUID userId, UUID unitId) {
        // Verify user belongs to tenant
        if (!userTenantRoleRepository.existsByUserIdAndTenantId(userId, tenantId)) {
            throw new IllegalArgumentException("Usuário não é membro deste tenant");
        }

        // Verify unit belongs to tenant
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada neste tenant"));

        // Check for duplicate
        if (assignmentRepository.existsByUserIdAndUnitId(userId, unitId)) {
            throw new IllegalArgumentException("Usuário já está associado a esta unidade");
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado"));

        UserUnitAssignment assignment = UserUnitAssignment.builder()
                .user(user)
                .unit(unit)
                .tenantId(tenantId)
                .build();
        assignmentRepository.save(assignment);
        mirrorSellerAssign(tenantId, userId, unit);

        return toResponse(unit, pricingRuleRepository.existsByUnitIdAndActiveTrue(unitId));
    }

    @Transactional
    public void remove(UUID tenantId, UUID userId, UUID unitId) {
        UserUnitAssignment assignment = assignmentRepository.findByUserIdAndUnitId(userId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Associação não encontrada"));

        if (!assignment.getTenantId().equals(tenantId)) {
            throw new IllegalArgumentException("Associação não pertence a este tenant");
        }

        assignmentRepository.delete(assignment);
        mirrorSellerRemove(tenantId, userId, unitId);
    }

    /*
     * O vínculo de unidade existe em duas tabelas: user_unit_assignments (acesso — vira o claim
     * unit_ids) e seller_unit_assignments (lista de vendedores da unidade + rodízio). Se o usuário é
     * vendedor, a lotação acompanha o acesso; sem isto, trocar a unidade em /usuarios deixava o
     * vendedor listado (e recebendo cotações) na unidade antiga.
     */
    private void mirrorSellerAssign(UUID tenantId, UUID userId, Unit unit) {
        Seller seller = sellerRepository.findByUserIdAndTenantId(userId, tenantId).orElse(null);
        if (seller == null || sellerUnitAssignmentRepository.existsBySellerIdAndUnitId(seller.getId(), unit.getId())) {
            return;
        }
        // Mesma regra do SellerService: só vendedor ACTIVE entra no rodízio, no fim da fila.
        Integer position = seller.getStatus() == SellerStatus.ACTIVE
                ? sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(unit.getId()) + 1
                : null;
        sellerUnitAssignmentRepository.save(SellerUnitAssignment.builder()
                .seller(seller)
                .unit(unit)
                .roundRobinPosition(position)
                .build());
    }

    private void mirrorSellerRemove(UUID tenantId, UUID userId, UUID unitId) {
        sellerRepository.findByUserIdAndTenantId(userId, tenantId)
                .flatMap(seller -> sellerUnitAssignmentRepository.findBySellerIdAndUnitId(seller.getId(), unitId))
                .ifPresent(sellerUnitAssignmentRepository::delete);
    }

    @Transactional(readOnly = true)
    public List<UnitResponse> getAssignments(UUID tenantId, UUID userId) {
        // Uma query para o tenant inteiro, como em UnitService: um `exists` por linha seria N+1 numa
        // resposta que já é uma lista.
        Set<UUID> withRules = pricingRuleRepository.findUnitIdsWithActiveRules(tenantId);
        return assignmentRepository.findAllByUserIdAndTenantId(userId, tenantId).stream()
                .map(UserUnitAssignment::getUnit)
                .map(unit -> toResponse(unit, withRules.contains(unit.getId())))
                .toList();
    }

    private UnitResponse toResponse(Unit unit, boolean hasPricingRules) {
        return new UnitResponse(
                unit.getId(), unit.getSlug(), unit.getName(), unit.getAddress(),
                unit.getCity(), unit.getState(),
                unit.getPhone(), unit.getEmail(),
                unit.getMetaPixelId(), unit.getGaMeasurementId(),
                unit.isActive(), hasPricingRules,
                unit.getCreatedAt(),
                unit.getWhatsappPhoneNumberId(),
                unit.isWhatsappEnabled()
        );
    }
}
