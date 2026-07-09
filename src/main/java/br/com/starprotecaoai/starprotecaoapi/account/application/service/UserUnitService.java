package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UserResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserUnitService {

    private final UserUnitAssignmentRepository assignmentRepository;
    private final UserRepository userRepository;
    private final UnitRepository unitRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;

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

        return toResponse(unit);
    }

    @Transactional
    public void remove(UUID tenantId, UUID userId, UUID unitId) {
        UserUnitAssignment assignment = assignmentRepository.findByUserIdAndUnitId(userId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Associação não encontrada"));

        if (!assignment.getTenantId().equals(tenantId)) {
            throw new IllegalArgumentException("Associação não pertence a este tenant");
        }

        assignmentRepository.delete(assignment);
    }

    @Transactional(readOnly = true)
    public List<UnitResponse> getAssignments(UUID tenantId, UUID userId) {
        return assignmentRepository.findAllByUserIdAndTenantId(userId, tenantId).stream()
                .map(UserUnitAssignment::getUnit)
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listSellersByUnit(UUID tenantId, UUID unitId, Pageable pageable) {
        unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada neste tenant"));

        return assignmentRepository
                .findUsersByUnitIdAndTenantIdAndRole(unitId, tenantId, TenantRole.SELLER, pageable)
                .map(user -> toUserResponse(user, TenantRole.SELLER.name()));
    }

    private UserResponse toUserResponse(User user, String role) {
        return new UserResponse(
                user.getId(), user.getEmail(), user.getFullName(),
                user.getPhone(), role, user.isActive(), user.getCreatedAt()
        );
    }

    private UnitResponse toResponse(Unit unit) {
        return new UnitResponse(
                unit.getId(), unit.getSlug(), unit.getName(), unit.getAddress(),
                unit.getCity(), unit.getState(), unit.isActive(),
                unit.getCreatedAt(),
                unit.getWhatsappPhoneNumberId(),
                unit.isWhatsappEnabled()
        );
    }
}
