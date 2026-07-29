package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import jakarta.persistence.EntityManager;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.util.UUID;

/**
 * Provisiona a credencial do platform admin a partir de variáveis de ambiente.
 *
 * <p>A migration {@code V7__seed_initial_data.sql} cria a linha-âncora do bootstrap admin
 * (id fixo, referenciado por V9 e V10) com hash inválido e conta inativa — de propósito:
 * nenhuma credencial utilizável nasce do repositório. Este runner é o único caminho para
 * tornar essa conta usável, e só age quando {@code BOOTSTRAP_ADMIN_EMAIL} e
 * {@code BOOTSTRAP_ADMIN_PASSWORD} estão definidos.
 *
 * <p>Em produção, defina-os com {@code fly secrets set}. Em CI, o workflow injeta valores
 * efêmeros para a suite E2E. É idempotente: reexecutar apenas reaplica o hash.
 *
 * <p><b>Por que o advisory lock:</b> {@code BaseEntity} tem {@code @Version}, então gravar o
 * admin é um {@code UPDATE ... WHERE id=? AND version=?}. Com duas ou mais máquinas subindo
 * em paralelo (deploy {@code bluegreen}, ou o release command sobrepondo o boot), todas leem
 * a mesma {@code version}, uma vence e as demais afetam 0 linhas — {@code StaleStateException}
 * propagada por um {@code ApplicationRunner} derruba o contexto e a máquina nunca fica
 * saudável. O lock serializa o trecho entre instâncias: quem chega depois espera, relê a
 * linha já atualizada e grava sobre a {@code version} corrente. É {@code xact}, então o
 * Postgres o libera sozinho no fim da transação, inclusive se o boot falhar.
 */
@Component
@Slf4j
public class BootstrapAdminRunner implements ApplicationRunner {

    /** Mesmo id de V7/V9/V10 — assumir esta linha preserva o papel OWNER e a flag platform_admin. */
    private static final UUID BOOTSTRAP_USER_ID =
            UUID.fromString("a0000000-0000-0000-0000-000000000001");

    /**
     * Chave do advisory lock. Derivada do id da conta-âncora para ser estável entre deploys e
     * não colidir por acaso com outro lock que venha a existir no mesmo banco.
     */
    private static final long BOOTSTRAP_LOCK_KEY = BOOTSTRAP_USER_ID.getMostSignificantBits();

    private static final int MIN_PASSWORD_LENGTH = 12;

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final EntityManager entityManager;
    private final TransactionTemplate transactionTemplate;
    private final String bootstrapEmail;
    private final String bootstrapPassword;

    public BootstrapAdminRunner(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            EntityManager entityManager,
            TransactionTemplate transactionTemplate,
            @Value("${app.bootstrap.admin.email:}") String bootstrapEmail,
            @Value("${app.bootstrap.admin.password:}") String bootstrapPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.entityManager = entityManager;
        this.transactionTemplate = transactionTemplate;
        this.bootstrapEmail = bootstrapEmail;
        this.bootstrapPassword = bootstrapPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(bootstrapEmail) || !StringUtils.hasText(bootstrapPassword)) {
            log.info("Bootstrap admin não configurado: a conta-âncora permanece inativa e sem "
                    + "credencial. Defina BOOTSTRAP_ADMIN_EMAIL e BOOTSTRAP_ADMIN_PASSWORD "
                    + "para provisionar o acesso inicial.");
            return;
        }

        if (bootstrapPassword.length() < MIN_PASSWORD_LENGTH) {
            // Falha o boot: melhor não subir do que subir com admin de senha fraca.
            throw new IllegalStateException(
                    "BOOTSTRAP_ADMIN_PASSWORD precisa ter ao menos " + MIN_PASSWORD_LENGTH
                            + " caracteres.");
        }

        transactionTemplate.executeWithoutResult(status -> provision());
    }

    /**
     * Roda inteiramente sob o advisory lock — inclusive a leitura. Ler antes de travar
     * reintroduziria a corrida: a instância que esperasse no lock gravaria com a
     * {@code version} que leu antes, já obsoleta.
     */
    private void provision() {
        entityManager.createNativeQuery("SELECT pg_advisory_xact_lock(:key)")
                .setParameter("key", BOOTSTRAP_LOCK_KEY)
                .getSingleResult();

        User admin = userRepository.findById(BOOTSTRAP_USER_ID).orElse(null);
        if (admin == null) {
            log.warn("Conta-âncora {} não encontrada — bootstrap admin não provisionado. "
                    + "Verifique se as migrations V7/V9/V10 foram aplicadas.", BOOTSTRAP_USER_ID);
            return;
        }

        String email = bootstrapEmail.trim().toLowerCase();

        userRepository.findByEmail(email)
                .filter(existing -> !existing.getId().equals(BOOTSTRAP_USER_ID))
                .ifPresent(existing -> {
                    throw new IllegalStateException(
                            "BOOTSTRAP_ADMIN_EMAIL já pertence a outro usuário — escolha outro "
                                    + "endereço ou remova o conflito antes de subir.");
                });

        admin.setEmail(email);
        admin.setPasswordHash(passwordEncoder.encode(bootstrapPassword));
        admin.setActive(true);
        admin.setEmailVerified(true);
        userRepository.save(admin);

        // Nunca logar a senha; o e-mail vai mascarado para não expor a conta em log agregado.
        log.info("Bootstrap admin provisionado para {}.", maskEmail(email));
    }

    private static String maskEmail(String email) {
        int at = email.indexOf('@');
        if (at <= 1) {
            return "***" + (at >= 0 ? email.substring(at) : "");
        }
        return email.charAt(0) + "***" + email.substring(at);
    }
}
