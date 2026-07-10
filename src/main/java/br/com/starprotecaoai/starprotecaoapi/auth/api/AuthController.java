package br.com.starprotecaoai.starprotecaoapi.auth.api;

import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.AuthResponse;
import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.LoginRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.RefreshTokenRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.application.service.AuthService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "Autenticação", description = "Autenticação e gerenciamento de sessões")
public class AuthController {

    private final AuthService authService;

    @Operation(summary = "Realizar login")
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @Operation(summary = "Atualizar token de acesso")
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @Operation(summary = "Realizar logout")
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal CustomUserDetails userDetails) {
        authService.logout(userDetails.getUserId(), userDetails.getTenantId());
        return ResponseEntity.noContent().build();
    }
}
