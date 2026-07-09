package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.RoundRobinConfigRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o get-or-create race-safe da config de round-robin (follow-up de concorrência do Fix #4):
 * insertIfAbsent cria a config quando ausente e é idempotente — dois acessos concorrentes numa unidade
 * nova não colidem no UNIQUE(unit_id). Valida também que o native query bate com o schema real.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class RoundRobinConfigCreationTest {

    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @Autowired
    private RoundRobinConfigRepository configRepository;
    @Autowired
    private UnitRepository unitRepository;
    @PersistenceContext
    private EntityManager em;

    @Test
    void insertIfAbsent_createsThenIsIdempotent() {
        Tenant tenant = em.getReference(Tenant.class, SEED_TENANT);
        Unit unit = unitRepository.saveAndFlush(Unit.builder()
                .tenant(tenant)
                .slug("rr-" + UUID.randomUUID())
                .name("RR Test Unit")
                .build());

        assertThat(configRepository.findByUnitId(unit.getId())).isEmpty();

        configRepository.insertIfAbsent(SEED_TENANT, unit.getId());
        assertThat(configRepository.findByUnitId(unit.getId())).isPresent();

        // segunda chamada (acesso concorrente) não estoura o UNIQUE(unit_id) — DO NOTHING
        configRepository.insertIfAbsent(SEED_TENANT, unit.getId());
        assertThat(configRepository.findByUnitId(unit.getId())).isPresent();
    }
}
