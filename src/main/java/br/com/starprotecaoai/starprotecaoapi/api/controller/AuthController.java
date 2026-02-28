package br.com.starprotecaoai.starprotecaoapi.api.controller;

import br.com.starprotecaoai.starprotecaoapi.application.dto.auth.AuthResponse;
import br.com.starprotecaoai.starprotecaoapi.application.dto.auth.LoginRequest;
import br.com.starprotecaoai.starprotecaoapi.application.dto.auth.RefreshTokenRequest;
import br.com.starprotecaoai.starprotecaoapi.application.service.AuthService;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.CustomUserDetails;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(authService.login(request));
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return ResponseEntity.ok(authService.refresh(request));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@AuthenticationPrincipal CustomUserDetails userDetails) {
        authService.logout(userDetails.getUserId());
        return ResponseEntity.noContent().build();
    }
}
