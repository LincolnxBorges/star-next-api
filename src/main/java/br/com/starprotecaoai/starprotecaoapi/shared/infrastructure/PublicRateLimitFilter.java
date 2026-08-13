package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.dto.ErrorResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.NonNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

/**
 * Freio do funil de cotação público. É o gate G3 da landing: os endpoints de
 * {@code /api/v1/public/tenants/**} são anônimos e o lookup de placa dispara <b>duas APIs pagas por
 * chamada</b> (PowerCRM + WDAPI FIPE). Sem freio há duas exposições — custo direto (drenar crédito de
 * API) e consulta veicular gratuita e ilimitada de qualquer placa do Brasil. Com uma landing por
 * unidade, a superfície multiplica por filiais × clientes.
 *
 * <h2>Escopo: o funil, não todo o {@code /api/v1/public/**}</h2>
 * O design pedia "escopar a {@code /api/v1/public/**}" para não atingir o painel. O mesmo raciocínio
 * exclui {@code /api/v1/public/whatsapp/**}: o webhook e o exchange de Flows são chamados pela Meta,
 * de um punhado de IPs, em volume legítimo e com retry — devolver 429 ali derrubaria mensagem de
 * cliente. O prefixo filtrado é, portanto, {@code /api/v1/public/tenants/}.
 *
 * <h2>Dois eixos, de propósito</h2>
 * <ul>
 *   <li><b>por IP</b> — segura o abuso trivial;</li>
 *   <li><b>por unidade</b> — IP distribuído contorna o limite por IP, mas o <em>alvo</em> não muda. É
 *       o eixo que detecta raspagem da tabela de preços de um cliente específico. Também é a rede de
 *       segurança do ponto abaixo.</li>
 * </ul>
 *
 * <h2>⚠️ O IP do cliente é confiável só até onde o proxy garante</h2>
 * Atrás do proxy da Fly, {@code Fly-Client-IP} é preenchido pela borda e é o valor bom.
 * {@code X-Forwarded-For} é fallback e <b>é forjável</b> por quem alcança a aplicação sem passar pela
 * borda — quem forja ganha chaves infinitas e fura o eixo por IP. Isso não é descuido: é o motivo de o
 * eixo por unidade existir e de {@link InMemoryRateLimiter} ter teto de chaves com degradação para
 * balde compartilhado.
 *
 * <p>Custos diferentes levam limites diferentes; teto único seria frouxo demais para o lookup ou
 * apertado demais para o page load. Os números vivem no {@code application.properties} e já estão
 * <b>divididos por 2</b> (duas máquinas, balde por instância — ver {@link InMemoryRateLimiter}).
 *
 * <h2>⚠️ Um freio precisa enxergar o path do mesmo jeito que o roteador</h2>
 * O Spring MVC roteia com {@code PathPatternParser}, que casa contra o {@code valueToMatch()} de cada
 * segmento — <b>percent-decodificado e sem matrix params</b>. Comparar {@code getRequestURI()} (a URI
 * <em>crua</em>) contra literais abre uma fresta entre as duas visões do mesmo path:
 * {@code vehicles/looku%70} e {@code vehicles/lookup;x=1} roteiam para o lookup e não casariam com
 * nenhum literal — o freio simplesmente sumiria, e com ele o gate G3 inteiro. Por isso
 * {@link #shouldNotFilter} e {@link #classify} operam sobre {@link #funnelSegments}, que decodifica
 * <b>por segmento</b>, exatamente como o roteador.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class PublicRateLimitFilter extends OncePerRequestFilter {

    /**
     * {@code /api/v1/public/tenants/} em segmentos. A aplicação não define
     * {@code server.servlet.context-path}, então {@code getRequestURI()} já é o path da aplicação —
     * se isso mudar um dia, o prefixo do contexto precisa ser recortado em {@link #funnelSegments}.
     */
    private static final List<String> FUNNEL_PREFIX_SEGMENTS = List.of("api", "v1", "public", "tenants");

    private final InMemoryRateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    @Value("${app.public-funnel.rate-limit.enabled:true}")
    private boolean enabled = true;

    // --- Eixo IP -------------------------------------------------------------------------------
    /** Page load da landing: folgado, é 1 query. */
    @Value("${app.public-funnel.rate-limit.unit-lookup.per-ip:30}")
    private int unitLookupPerIp = 30;
    @Value("${app.public-funnel.rate-limit.unit-lookup.per-ip-window:PT1M}")
    private Duration unitLookupPerIpWindow = Duration.ofMinutes(1);

    /** Restritivo: é o que sangra. Um humano cotando testa 1–3 placas; muito acima disso é automação. */
    @Value("${app.public-funnel.rate-limit.vehicle-lookup.per-ip:6}")
    private int vehicleLookupPerIp = 6;
    @Value("${app.public-funnel.rate-limit.vehicle-lookup.per-ip-window:PT10M}")
    private Duration vehicleLookupPerIpWindow = Duration.ofMinutes(10);

    /** Intermediário: 1 lookup + escrita. */
    @Value("${app.public-funnel.rate-limit.quotation.per-ip:5}")
    private int quotationPerIp = 5;
    @Value("${app.public-funnel.rate-limit.quotation.per-ip-window:PT10M}")
    private Duration quotationPerIpWindow = Duration.ofMinutes(10);

    /**
     * Autopreenchimento de endereço: uma chamada externa (ViaCep) por requisição, mas grátis e
     * cacheada — por isso mais folgado que o lookup de placa (que gasta duas APIs pagas) e mais
     * apertado que o page load. Um visitante preenche 1 CEP; 20 num intervalo de 10min já é automação.
     */
    @Value("${app.public-funnel.rate-limit.cep.per-ip:20}")
    private int cepPerIp = 20;
    @Value("${app.public-funnel.rate-limit.cep.per-ip-window:PT10M}")
    private Duration cepPerIpWindow = Duration.ofMinutes(10);

    // --- Eixo unidade --------------------------------------------------------------------------
    @Value("${app.public-funnel.rate-limit.unit-lookup.per-unit:600}")
    private int unitLookupPerUnit = 600;
    @Value("${app.public-funnel.rate-limit.vehicle-lookup.per-unit:100}")
    private int vehicleLookupPerUnit = 100;
    @Value("${app.public-funnel.rate-limit.quotation.per-unit:60}")
    private int quotationPerUnit = 60;
    @Value("${app.public-funnel.rate-limit.per-unit-window:PT1H}")
    private Duration perUnitWindow = Duration.ofHours(1);

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        return !enabled || funnelSegments(request) == null;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain)
            throws ServletException, IOException {

        Target target = classify(request);
        if (target == null) {
            // Rota desconhecida sob o prefixo do funil: deixa passar e o Spring devolve 404. Não é
            // trabalho deste filtro decidir o que existe.
            filterChain.doFilter(request, response);
            return;
        }

        // PONTO DE EXTENSÃO — captcha por tenant. O design decidiu que captcha é REATIVO, não Fase 0:
        // ele cobra pedágio de conversão justamente em tráfego pago. Quando for preciso ativá-lo sob
        // abuso direcionado, é aqui que entra (flag por tenant lida do banco → exigir token antes de
        // consumir o balde), sem redeploy e sem tocar em controller nem service.

        // Eixo IP primeiro, e só consome o balde da unidade se ele passar: um atacante já barrado pelo
        // IP não deve drenar a cota da unidade, senão o bloqueio dele vira negação de serviço para os
        // visitantes legítimos daquela filial.
        long retryAfter = rateLimiter.acquire("ip:" + target.kind() + ":" + clientIp(request), target.perIp());
        if (retryAfter == 0 && target.perUnit() != null) {
            retryAfter = rateLimiter.acquire("unit:" + target.kind() + ":" + target.unitKey(), target.perUnit());
        }

        if (retryAfter > 0) {
            log.warn("Rate limit no funil público: {} {} (unidade {}), retry em {}s",
                    request.getMethod(), request.getRequestURI(), target.unitKey(), retryAfter);
            reject(response, retryAfter);
            return;
        }

        filterChain.doFilter(request, response);
    }

    /**
     * Devolve 429 com {@code Retry-After}. A landing trata isso como mensagem amigável — nunca erro
     * cru na cara do visitante.
     */
    private void reject(HttpServletResponse response, long retryAfterSeconds) throws IOException {
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(retryAfterSeconds));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(objectMapper.writeValueAsString(ErrorResponse.of(
                429, "Too Many Requests",
                "Muitas tentativas. Tente novamente em " + retryAfterSeconds + " segundos.")));
    }

    /**
     * Os segmentos do path <b>sob</b> {@code /api/v1/public/tenants/}, decodificados segmento a
     * segmento e sem matrix params — a mesma visão que o {@code PathPatternParser} usa para rotear.
     *
     * <p>A decodificação tem de ser <b>por segmento</b>. Decodificar a string inteira antes de fatiar
     * (o que {@code UrlPathHelper.getPathWithinApplication(...)} + {@code split("/")} faria) trata um
     * {@code %2F} no slug como separador: os índices deslizam, {@link #classify} devolve {@code null}
     * e a fresta reabre por outro caminho.
     *
     * @return {@code null} quando a requisição não está sob o prefixo do funil.
     */
    private static List<String> funnelSegments(HttpServletRequest request) {
        List<String> segments;
        try {
            segments = PathContainer.parsePath(request.getRequestURI(), PathContainer.Options.HTTP_PATH)
                    .elements().stream()
                    .filter(PathContainer.PathSegment.class::isInstance)
                    .map(element -> ((PathContainer.PathSegment) element).valueToMatch())
                    .toList();
        } catch (IllegalArgumentException ex) {
            // %-sequence inválida. O roteamento do Spring faz este mesmo parse e falha igual, então
            // nenhum handler roda e não há chamada paga a proteger: deixa seguir para o tratamento
            // padrão de erro em vez de mascarar como 429.
            return null;
        }
        int prefix = FUNNEL_PREFIX_SEGMENTS.size();
        if (segments.size() <= prefix || !segments.subList(0, prefix).equals(FUNNEL_PREFIX_SEGMENTS)) {
            return null;
        }
        return segments.subList(prefix, segments.size());
    }

    /**
     * Classifica a requisição pelo par (método, forma do path). Sob {@code /api/v1/public/tenants/} os
     * segmentos são {@code {tenantId}/units/slug/{unitSlug}} ou
     * {@code {tenantId}/units/{unitId}/(vehicles/lookup|quotations)}.
     *
     * @return {@code null} quando o path não é nenhum dos três endpoints do funil.
     */
    private Target classify(HttpServletRequest request) {
        List<String> parts = funnelSegments(request);
        if (parts == null || parts.size() < 3) {
            return null;
        }
        String tenantId = parts.get(0);
        String method = request.getMethod();

        // {tenantId}/cep/{cep} — SEM segundo eixo, de propósito. O análogo seria um balde por tenant,
        // mas este endpoint não valida o tenantId (ele não autoriza nada aqui): bastaria variar o UUID
        // para escapar do balde. Um eixo que o atacante escolhe não é um eixo.
        if (parts.size() == 3 && "cep".equals(parts.get(1)) && HttpMethod.GET.matches(method)) {
            return new Target("cep", tenantId,
                    new InMemoryRateLimiter.Limit(cepPerIp, cepPerIpWindow), null);
        }

        if (parts.size() < 4 || !"units".equals(parts.get(1))) {
            return null;
        }

        if (parts.size() == 4 && "slug".equals(parts.get(2)) && HttpMethod.GET.matches(method)) {
            // Chave por tenant+slug: o unitId ainda não é conhecido neste passo.
            return new Target("unit-lookup", tenantId + "/" + parts.get(3),
                    new InMemoryRateLimiter.Limit(unitLookupPerIp, unitLookupPerIpWindow),
                    new InMemoryRateLimiter.Limit(unitLookupPerUnit, perUnitWindow));
        }
        String unitId = parts.get(2);
        if (parts.size() == 5 && "vehicles".equals(parts.get(3)) && "lookup".equals(parts.get(4))
                && HttpMethod.POST.matches(method)) {
            return new Target("vehicle-lookup", unitId,
                    new InMemoryRateLimiter.Limit(vehicleLookupPerIp, vehicleLookupPerIpWindow),
                    new InMemoryRateLimiter.Limit(vehicleLookupPerUnit, perUnitWindow));
        }
        if (parts.size() == 4 && "quotations".equals(parts.get(3)) && HttpMethod.POST.matches(method)) {
            return new Target("quotation", unitId,
                    new InMemoryRateLimiter.Limit(quotationPerIp, quotationPerIpWindow),
                    new InMemoryRateLimiter.Limit(quotationPerUnit, perUnitWindow));
        }
        return null;
    }

    /** Ver a ressalva de forjabilidade no Javadoc da classe. */
    private String clientIp(HttpServletRequest request) {
        String flyClientIp = request.getHeader("Fly-Client-IP");
        if (flyClientIp != null && !flyClientIp.isBlank()) {
            return flyClientIp.trim();
        }
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /** {@code perUnit} nulo = só o eixo por IP se aplica (ver o caso do CEP em {@link #classify}). */
    private record Target(String kind, String unitKey,
                          InMemoryRateLimiter.Limit perIp, InMemoryRateLimiter.Limit perUnit) {}
}
