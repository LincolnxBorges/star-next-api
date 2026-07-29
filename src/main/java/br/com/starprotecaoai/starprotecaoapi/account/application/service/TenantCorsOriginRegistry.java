package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.HostnameRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Allowlist de origins de CORS derivada de {@code tenants.custom_domain}.
 *
 * <p>Existe para que colocar um cliente novo no ar seja só cadastrar o domínio no painel admin.
 * Antes, cada domínio customizado exigia editar o secret {@code APP_CORS_ALLOWED_ORIGINS} e
 * redeployar a API — passo manual, fácil de esquecer, e cujo sintoma quando esquecido é opaco
 * (o front carrega e toda chamada morre no preflight).
 *
 * <p><b>Por que um snapshot do conjunto inteiro, e não um cache por origin.</b> O preflight
 * {@code OPTIONS} é avaliado pelo {@code CorsFilter} <em>antes</em> do {@code JwtAuthenticationFilter}
 * e encerra a chain ali — é superfície não autenticada. Consultar o banco por origin faria de
 * qualquer requisição anônima com {@code Origin} arbitrário uma query, o que é um vetor de carga.
 * Carregando o conjunto todo (dezenas de tenants, é B2B), origin desconhecida nunca toca o banco.
 *
 * <p><b>Por que TTL e não invalidação por evento.</b> Produção roda 2 máquinas (bluegreen), então um
 * evento de aplicação só invalidaria a instância que atendeu o request — o admin veria o domínio
 * valer ou não conforme a máquina sorteada pelo balanceador. O recarregamento periódico é o que
 * torna o comportamento uniforme entre instâncias; a janela de propagação é o preço consciente de
 * não haver cache distribuído.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TenantCorsOriginRegistry {

    private static final String ORIGIN_PREFIX = "https://app.";

    private final TenantRepository tenantRepository;

    /**
     * Volatile porque é escrito pela thread do scheduler e lido pelas threads de request. A troca é
     * sempre por um {@code Set} novo e imutável — nunca mutação in-place —, então o leitor enxerga o
     * snapshot antigo ou o novo, nunca um estado parcial.
     */
    private volatile Set<String> allowedOrigins = Set.of();

    /**
     * Carga no boot. Sem isto a máquina atenderia com a allowlist dinâmica vazia até o primeiro
     * disparo do {@code @Scheduled} — numa janela de deploy, todo cliente com domínio próprio
     * tomaria erro de CORS.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void loadOnStartup() {
        refresh();
    }

    /**
     * Sem {@code @Transactional} de propósito, ao contrário dos outros jobs do projeto
     * ({@code RefreshTokenCleanupJob}, {@code FinancialOverdueJob}): aqui é uma única leitura, e o
     * método do Spring Data já abre a sua própria transação. Anotar não ajudaria e ainda esconderia
     * uma armadilha — {@link #loadOnStartup()} chama este método diretamente ({@code this.refresh()}),
     * e auto-invocação não passa pelo proxy, então a anotação seria ignorada justamente na carga de boot.
     * Como a query devolve projeção de {@code String}, não há LAZY para explodir com {@code open-in-view=false}.
     */
    @Scheduled(
            initialDelayString = "${app.cors.tenant-domains.refresh-interval:PT60S}",
            fixedDelayString = "${app.cors.tenant-domains.refresh-interval:PT60S}")
    public void refresh() {
        try {
            Set<String> origins = tenantRepository.findActiveCustomDomains().stream()
                    .map(this::toOrigin)
                    .filter(Objects::nonNull)
                    .collect(Collectors.toUnmodifiableSet());

            if (!origins.equals(allowedOrigins)) {
                log.info("Allowlist de CORS por tenant atualizada: {} origin(s)", origins.size());
            }
            allowedOrigins = origins;
        } catch (Exception e) {
            // Deliberadamente NÃO zera o snapshot: um blip no Postgres derrubaria o front de todos os
            // clientes com domínio próprio até o refresh seguinte, transformando uma falha transitória
            // de banco em incidente de disponibilidade. Servir a lista antiga é o degradado correto.
            log.warn("Falha ao recarregar a allowlist de CORS por tenant; mantendo o snapshot anterior"
                    + " ({} origin(s))", allowedOrigins.size(), e);
        }
    }

    /**
     * O tenant-resolver do front serve o tenant em {@code app.{dominio}}, então é essa — e somente
     * essa — a origin liberada. O domínio nu fica de fora de propósito: liberá-lo daria ao site
     * institucional do cliente acesso de origin à API sem que ninguém tenha pedido.
     *
     * <p>O valor do banco é <b>revalidado</b>, não só normalizado. A validação do DTO cobre apenas
     * escritas futuras pelo {@code adminUpdate}; linhas gravadas antes de ela existir, ou um
     * {@code UPDATE} manual num incidente, chegam aqui sem passar por ela. Descartar é o degradado
     * certo: um domínio malformado deixa de funcionar, em vez de virar uma origin inesperada.
     */
    private String toOrigin(String customDomain) {
        String host = HostnameRules.normalize(customDomain);
        if (host == null) {
            log.warn("tenants.custom_domain inválido, ignorado na allowlist de CORS: '{}'", customDomain);
            return null;
        }
        return ORIGIN_PREFIX + host;
    }

    /** Lookup O(1) — roda em toda requisição sob {@code /api/}, inclusive preflight. */
    public boolean isAllowed(String origin) {
        return origin != null && allowedOrigins.contains(origin);
    }

    /** Tamanho atual do snapshot. Existe para os testes e para diagnóstico em log. */
    public int size() {
        return allowedOrigins.size();
    }
}
