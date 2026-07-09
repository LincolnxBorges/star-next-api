package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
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
 * Prova que as credenciais Meta são cifradas em repouso (#6): a coluna no banco fica com o valor
 * cifrado ('enc:...'), mas a leitura pela entidade decifra de volta — end-to-end via o
 * EncryptedStringConverter aplicado no Tenant (valida também o wiring converter↔Spring).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class TenantCredentialEncryptionTest {

    private static final UUID SEED_USER = UUID.fromString("a0000000-0000-0000-0000-000000000001");

    @Autowired private TenantRepository tenantRepository;
    @PersistenceContext private EntityManager em;

    @Test
    void whatsappAppSecret_isEncryptedAtRest_butReadableViaEntity() {
        String secret = "super-secret-app-secret-value";
        Tenant tenant = tenantRepository.saveAndFlush(Tenant.builder()
                .slug("enc-" + UUID.randomUUID())
                .name("Encryption Test Tenant")
                .ownerId(SEED_USER)
                .whatsappAppSecret(secret)
                .build());
        UUID id = tenant.getId();
        em.clear();

        // coluna crua no banco: cifrada, sem o segredo em texto claro
        String raw = (String) em.createNativeQuery(
                        "SELECT whatsapp_app_secret FROM tenants WHERE id = :id")
                .setParameter("id", id)
                .getSingleResult();
        assertThat(raw).startsWith("enc:").doesNotContain(secret);

        // leitura pela entidade: decifra de volta
        Tenant reloaded = tenantRepository.findById(id).orElseThrow();
        assertThat(reloaded.getWhatsappAppSecret()).isEqualTo(secret);
    }
}
