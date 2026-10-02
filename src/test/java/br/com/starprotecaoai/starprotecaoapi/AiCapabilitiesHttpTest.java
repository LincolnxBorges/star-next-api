package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * {@code GET .../ai/capabilities} pela filter chain real (JWT + {@code @PreAuthorize} + validação de unidade). A
 * api-key vazia é forçada aqui: o ponto do endpoint é existir <b>sem</b> ela (o {@code /chat} some → 404) e
 * dizer {@code enabled:false} — o {@code .env} local, se tiver chave, não pode decidir o resultado do teste.
 */
@SpringBootTest(properties = "spring.ai.anthropic.api-key=")
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AiCapabilitiesHttpTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider jwtTokenProvider;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private UnitRepository unitRepository;
    @Autowired private UserRepository userRepository;

    private static String path(UUID tenantId, UUID unitId) {
        return "/api/v1/tenants/" + tenantId + "/units/" + unitId + "/ai/capabilities";
    }

    private String bearer(UUID tenantId, String role, List<UUID> unitIds, boolean platformAdmin) {
        return "Bearer " + jwtTokenProvider.generateAccessToken(
                UUID.randomUUID(), "u@tenant.test", tenantId, role, unitIds, platformAdmin);
    }

    @Test
    void semChaveResponde200DesligadoEnquantoOChatNaoExiste() throws Exception {
        Unit unit = seedUnit(seedTenant());
        UUID tenantId = unit.getTenant().getId();
        String token = bearer(tenantId, "MANAGER", List.of(unit.getId()), false);

        mockMvc.perform(get(path(tenantId, unit.getId())).header("Authorization", token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.tools").isEmpty());
    }

    @Test
    void unidadeDeOutroTenantNoPathDa403() throws Exception {
        Unit minha = seedUnit(seedTenant());
        Unit alheia = seedUnit(seedTenant());
        UUID tenantId = minha.getTenant().getId();
        // OWNER não é escopado por unidade no JWT — o que barra é a unidade não pertencer ao tenant do JWT.
        String token = bearer(tenantId, "OWNER", List.of(), false);

        mockMvc.perform(get(path(tenantId, alheia.getId())).header("Authorization", token))
                .andExpect(status().isForbidden());
    }

    @Test
    void platformAdminDa403ComoNoChat() throws Exception {
        Unit unit = seedUnit(seedTenant());
        String token = bearer(null, "OWNER", List.of(), true);

        mockMvc.perform(get(path(unit.getTenant().getId(), unit.getId())).header("Authorization", token))
                .andExpect(status().isForbidden());
    }

    @Test
    void semTokenDa401() throws Exception {
        mockMvc.perform(get(path(UUID.randomUUID(), UUID.randomUUID())))
                .andExpect(status().isUnauthorized());
    }

    private Tenant seedTenant() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User owner = userRepository.save(User.builder()
                .email("owner-" + suffix + "@t.com").passwordHash("x").fullName("Owner " + suffix).active(true).build());
        return tenantRepository.save(Tenant.builder()
                .slug("cap-" + suffix).name("Tenant " + suffix).ownerId(owner.getId()).active(true).build());
    }

    private Unit seedUnit(Tenant tenant) {
        return unitRepository.save(Unit.builder()
                .tenant(tenant).slug("u-" + UUID.randomUUID().toString().substring(0, 8)).name("Unidade").active(true)
                .build());
    }
}
