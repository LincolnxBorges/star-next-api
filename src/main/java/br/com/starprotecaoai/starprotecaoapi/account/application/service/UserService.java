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

        if (userRepository.existsByEmail(request.email())) {
            // User already exists — just add to tenant
            User existingUser = userRepository.findByEmail(request.email()).orElseThrow();
            if (userTenantRoleRepository.existsByUserIdAndTenantId(existingUser.getId(), tenantId)) {
                throw new IllegalArgumentException("Usuário já é membro deste tenant");
            }
            UserTenantRole role = UserTenantRole.builder()
                    .user(existingUser)
                    .tenant(tenant)
                    .role(request.role())
                    .active(true)
                    .build();
            userTenantRoleRepository.save(role);
            return toResponse(existingUser, request.role().name());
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

        return toResponse(user, request.role().name());
    }

    @Transactional(readOnly = true)
    public UserResponse getById(UUID tenantId, UUID userId) {
        UserTenantRole membership = userTenantRoleRepository.findByUserIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado neste tenant"));
        return toResponse(membership.getUser(), membership.getRole().name());
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> listByTenant(UUID tenantId, Pageable pageable) {
        return userTenantRoleRepository.findAllByTenantId(tenantId, pageable)
                .map(m -> toResponse(m.getUser(), m.getRole().name()));
    }

    @Transactional
    public UserResponse update(UUID tenantId, UUID userId, UpdateUserRequest request) {
        UserTenantRole membership = userTenantRoleRepository.findByUserIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado neste tenant"));
        User user = membership.getUser();

        if (request.fullName() != null) user.setFullName(request.fullName());
        if (request.phone() != null) user.setPhone(request.phone());
        if (request.active() != null) user.setActive(request.active());

        userRepository.save(user);
        return toResponse(user, membership.getRole().name());
    }

    @Transactional
    public void remove(UUID tenantId, UUID userId) {
        UserTenantRole membership = userTenantRoleRepository.findByUserIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado neste tenant"));
        membership.setActive(false);
        userTenantRoleRepository.save(membership);
    }

    @Transactional
    public UserResponse changeRole(UUID tenantId, UUID userId, TenantRole newRole) {
        validateRoleAssignment(newRole);

        UserTenantRole membership = userTenantRoleRepository.findByUserIdAndTenantId(userId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado neste tenant"));
        membership.setRole(newRole);
        userTenantRoleRepository.save(membership);
        return toResponse(membership.getUser(), newRole.name());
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

    private UserResponse toResponse(User user, String role) {
        return new UserResponse(
                user.getId(), user.getEmail(), user.getFullName(),
                user.getPhone(), role, user.isActive(), user.getCreatedAt()
        );
    }
}
