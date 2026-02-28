package br.com.starprotecaoai.starprotecaoapi.account.api;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UserResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.service.UserService;
import br.com.starprotecaoai.starprotecaoapi.membership.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/users")
@RequiredArgsConstructor
public class UserController {

    private final UserService userService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UserResponse> create(
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateUserRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userService.create(tenantId, request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Page<UserResponse>> list(
            @PathVariable UUID tenantId, Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(userService.listByTenant(tenantId, pageable));
    }

    @GetMapping("/{userId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    public ResponseEntity<UserResponse> getById(
            @PathVariable UUID tenantId, @PathVariable UUID userId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(userService.getById(tenantId, userId));
    }

    @PutMapping("/{userId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UserResponse> update(
            @PathVariable UUID tenantId, @PathVariable UUID userId,
            @Valid @RequestBody UpdateUserRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(userService.update(tenantId, userId, request));
    }

    @DeleteMapping("/{userId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> remove(
            @PathVariable UUID tenantId, @PathVariable UUID userId) {
        tenantAccessValidator.validateAccess(tenantId);
        userService.remove(tenantId, userId);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{userId}/role")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<UserResponse> changeRole(
            @PathVariable UUID tenantId, @PathVariable UUID userId,
            @RequestParam TenantRole role) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(userService.changeRole(tenantId, userId, role));
    }
}
