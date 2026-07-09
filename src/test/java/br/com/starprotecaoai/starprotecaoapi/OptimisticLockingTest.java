package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que o @Version do BaseEntity (Fix #4) está ativo: a coluna existe (migration V38 validada pelo
 * Hibernate) e o Hibernate incrementa a versão a cada update — a base do optimistic locking.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class OptimisticLockingTest {

    @PersistenceContext
    private EntityManager em;

    @Test
    void version_startsAtZero_andIncrementsOnUpdate() {
        User user = User.builder()
                .email("version-" + UUID.randomUUID() + "@test.com")
                .passwordHash("hash")
                .fullName("Version Test")
                .build();

        em.persist(user);
        em.flush();
        assertThat(user.getVersion()).isEqualTo(0L);

        em.clear();
        User loaded = em.find(User.class, user.getId());
        assertThat(loaded.getVersion()).isEqualTo(0L);

        loaded.setFullName("Changed Name");
        em.flush();
        assertThat(loaded.getVersion()).isEqualTo(1L);
    }
}
