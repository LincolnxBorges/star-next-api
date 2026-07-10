package br.com.starprotecaoai.starprotecaoapi.auth.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantContextHolder;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider jwtTokenProvider;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                     @NonNull HttpServletResponse response,
                                     @NonNull FilterChain filterChain)
            throws ServletException, IOException {
        try {
            String token = extractToken(request);

            if (token != null) {
                // Parseia o JWT UMA vez (a assinatura HMAC é verificada aqui). Token inválido/expirado
                // → segue sem autenticação, e o endpoint protegido responde 401.
                try {
                    Claims claims = jwtTokenProvider.parseAccessToken(token);

                    UUID userId = jwtTokenProvider.extractUserId(claims);
                    String email = claims.get("email", String.class);
                    UUID tenantId = jwtTokenProvider.extractTenantId(claims);
                    String role = jwtTokenProvider.extractRole(claims);
                    List<UUID> unitIds = jwtTokenProvider.extractUnitIds(claims);
                    boolean platformAdmin = jwtTokenProvider.extractPlatformAdmin(claims);

                    CustomUserDetails userDetails = new CustomUserDetails(
                            userId, email, "", tenantId, role, unitIds, true, platformAdmin
                    );

                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    userDetails, null, userDetails.getAuthorities()
                            );
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    if (tenantId != null) {
                        TenantContextHolder.setCurrentTenant(tenantId);
                    }
                } catch (JwtException | IllegalArgumentException e) {
                    // token malformado/assinatura inválida/expirado — não autentica
                }
            }

            filterChain.doFilter(request, response);
        } finally {
            TenantContextHolder.clear();
        }
    }

    private String extractToken(HttpServletRequest request) {
        String header = request.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return null;
    }
}
