package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UserResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final TenantRepository tenantRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserResponse create(UUID tenantId, CreateUserRequest request) {
        validateRoleAssignment(request.role());

        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));

        var existing = userRepository.findByEmail(request.email());
        if (existing.isPresent()) {
            User existingUser = existing.get();
            var membership = userTenantRoleRepository.findByUserIdAndTenantId(existingUser.getId(), tenantId);
            if (membership.isPresent()) {
                UserTenantRole m = membership.get();
                if (m.isActive()) {
                    throw new IllegalArgumentException("Usuário já é membro deste tenant");
                }
                // Reativa a membership inativa (fecha o beco-sem-saída do remove); o usuário mantém as
                // próprias credenciais — a senha do request não sobrescreve a existente.
                m.setActive(true);
                m.setRole(request.role());
                userTenantRoleRepository.save(m);
                return toResponse(existingUser, request.role().name(), true);
            }
            // User existe, mas é de OUTRO tenant: não anexar silenciosamente nem ecoar PII dele.
            throw new IllegalArgumentException("Não foi possível criar o usuário com os dados informados");
        }

        User user = User.builder()
                .email(request.email())
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName())
                .phone(request.phone())
                .active(true)
                .emailVerified(false)
                .build();
        user = userRepository.save(user);

        UserTenantRole role = UserTenantRole.builder()
                .user(user)
                .tenant(tenant)
                .role(request.role())
                .active(true)
                .build();
        userTenantRoleRepository.save(role);

        return toResponse(user, request.role().name(), true);
    }

    @Transactional(readOnly = true)
    public UserResponse getById(UUID tenantId, UUID userId) {
        UserTenantRole membership = findActiveMembershipOrThrow(userId, tenantId);
        return toResponse(membership.getUser(), membership.getRole().name(), membership.isActive());
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listByTenant(UUID tenantId, Pageable pageable) {
        return userTenantRoleRepository.findAllByTenantIdAndActiveTrue(tenantId, pageable)
                .map(m -> toResponse(m.getUser(), m.getRole().name(), m.isActive()));
    }

    @Transactional
    public UserResponse update(UUID tenantId, UUID userId, UpdateUserRequest request) {
        UserTenantRole membership = findActiveMembershipOrThrow(userId, tenantId);
        User user = membership.getUser();

        if (request.fullName() != null) user.setFullName(request.fullName());
        if (request.phone() != null) user.setPhone(request.phone());
        // `active` é escopado à MEMBERSHIP deste tenant — nunca ao User global (que bloquearia o login
        // do usuário em TODOS os tenants). Desativar via update equivale ao remove().
        if (request.active() != null) membership.setActive(request.active());

        userRepository.save(user);
        userTenantRoleRepository.save(membership);
        return toResponse(user, membership.getRole().name(), membership.isActive());
    }

    @Transactional
    public void remove(UUID tenantId, UUID userId) {
        UserTenantRole membership = findActiveMembershipOrThrow(userId, tenantId);
        membership.setActive(false);
        userTenantRoleRepository.save(membership);
    }

    @Transactional
    public UserResponse changeRole(UUID tenantId, UUID userId, TenantRole newRole) {
        validateRoleAssignment(newRole);

        UserTenantRole membership = findActiveMembershipOrThrow(userId, tenantId);
        membership.setRole(newRole);
        userTenantRoleRepository.save(membership);
        return toResponse(membership.getUser(), newRole.name(), membership.isActive());
    }

    private UserTenantRole findActiveMembershipOrThrow(UUID userId, UUID tenantId) {
        return userTenantRoleRepository.findByUserIdAndTenantIdAndActiveTrue(userId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado neste tenant"));
    }

    private void validateRoleAssignment(TenantRole targetRole) {
        if (targetRole == TenantRole.OWNER) {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof CustomUserDetails userDetails) {
                if (!TenantRole.OWNER.name().equals(userDetails.getRole())) {
                    throw new IllegalArgumentException("Apenas o proprietário pode atribuir o papel de proprietário");
                }
            }
        }
    }

    private UserResponse toResponse(User user, String role, boolean membershipActive) {
        // `active` reflete a membership NESTE tenant, não o flag global do User.
        return new UserResponse(
                user.getId(), user.getEmail(), user.getFullName(),
                user.getPhone(), role, membershipActive, user.getCreatedAt()
        );
    }
}
