package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.service.UserService;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Um MANAGER/SELLER sem vínculo de unidade nasce com o claim {@code unit_ids} vazio, a listagem de
 * unidades volta vazia e o painel não tem para onde levá-lo — o bug do login em loop com tela preta.
 * Contra o Postgres real porque o ponto frágil é de persistência: o assign roda na MESMA transação
 * da membership recém-salva e depende do auto-flush do Hibernate para enxergá-la. Com mock isso
 * passa sempre; aqui, não.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class UserUnitScopeOnCreateTest {

    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @Autowired
    private UserService userService;
    @Autowired
    private UnitRepository unitRepository;
    @Autowired
    private UserUnitAssignmentRepository assignmentRepository;
    @PersistenceContext
    private EntityManager em;

    private Unit newUnit() {
        Tenant tenant = em.getReference(Tenant.class, SEED_TENANT);
        return unitRepository.saveAndFlush(Unit.builder()
                .tenant(tenant)
                .slug("scope-" + UUID.randomUUID())
                .name("Unidade de Escopo")
                .build());
    }

    private CreateUserRequest request(TenantRole role, List<UUID> unitIds) {
        return new CreateUserRequest(
                "escopo-" + UUID.randomUUID() + "@x.com", "senha12345",
                "Usuário de Escopo", null, role, unitIds);
    }

    @Test
    void managerCreatedWithUnit_getsTheAssignmentPersisted() {
        Unit unit = newUnit();

        var created = userService.create(SEED_TENANT, request(TenantRole.MANAGER, List.of(unit.getId())));

        // Sem o flush correto, o assign falharia com "Usuário não é membro deste tenant".
        var assigned = assignmentRepository.findAllByUserIdAndTenantId(created.id(), SEED_TENANT)
                .stream().map(UserUnitAssignment::getUnit).map(BaseEntity::getId).toList();
        assertThat(assigned).containsExactly(unit.getId());
    }

    @Test
    void sellerCreatedWithoutUnits_isRejected() {
        assertThatThrownBy(() -> userService.create(SEED_TENANT, request(TenantRole.SELLER, List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("unidade");
    }

    @Test
    void adminCreatedWithoutUnits_isAllowed() {
        // OWNER/ADMIN enxergam o tenant inteiro: a lista de unidades não se aplica a eles.
        var created = userService.create(SEED_TENANT, request(TenantRole.ADMIN, null));

        assertThat(created.role()).isEqualTo("ADMIN");
        assertThat(assignmentRepository.findAllByUserIdAndTenantId(created.id(), SEED_TENANT)).isEmpty();
    }
}
