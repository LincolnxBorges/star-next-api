package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.infrastructure.WdApiFipeClient;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.FlowExchangeRequest;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.FlowExchangeResponse;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class WhatsAppFlowsExchangeService {

    private static final String SCREEN_PLACA           = "TELA_PLACA";
    private static final String SCREEN_VEICULO         = "TELA_VEICULO";
    private static final String SCREEN_DADOS_PESSOAIS  = "TELA_DADOS_PESSOAIS";
    private static final String SCREEN_RESUMO          = "TELA_RESUMO";

    private static final List<Map<String, String>> CATEGORY_OPTIONS = List.of(
            Map.of("id", "NORMAL",     "title", "Normal"),
            Map.of("id", "ESPECIAL",   "title", "Especial"),
            Map.of("id", "UTILITARIO", "title", "Utilitário"),
            Map.of("id", "MOTO",       "title", "Moto")
    );

    private static final List<Map<String, String>> USAGE_OPTIONS = List.of(
            Map.of("id", "PARTICULAR", "title", "Particular"),
            Map.of("id", "COMERCIAL",  "title", "Comercial / App")
    );

    private final WdApiFipeClient wdApiFipeClient;
    private final PricingRuleService pricingRuleService;
    private final WhatsAppFlowSessionService sessionService;

    /**
     * Ponto de entrada do exchange endpoint. Roteia pelo action + screen do request.
     */
    public FlowExchangeResponse process(FlowExchangeRequest request) {
        if (request.isPing()) {
            return FlowExchangeResponse.ping();
        }

        Optional<WhatsAppFlowSession> sessionOpt = sessionService.findByFlowToken(request.flowToken());
        if (sessionOpt.isEmpty()) {
            log.warn("Sessão não encontrada para flowToken={}", request.flowToken());
            return FlowExchangeResponse.stayWithError(
                    SCREEN_PLACA, "Sessão expirada. Por favor, envie uma nova mensagem para reiniciar.");
        }
        WhatsAppFlowSession session = sessionOpt.get();

        if (request.isInit()) {
            return FlowExchangeResponse.navigateTo(SCREEN_PLACA, Map.of("error_message", ""));
        }

        if (!request.isDataExchange()) {
            log.debug("Action '{}' não tratada — retornando ping", request.action());
            return FlowExchangeResponse.ping();
        }

        return switch (request.screen()) {
            case null -> {
                // payload data_exchange decifrável mas sem screen — não pode dar NPE no switch
                log.warn("Screen ausente no data_exchange — ignorando");
                yield FlowExchangeResponse.ping();
            }
            case SCREEN_PLACA          -> handlePlacaScreen(request, session);
            case SCREEN_VEICULO        -> handleVeiculoScreen(request, session);
            case SCREEN_DADOS_PESSOAIS -> handleDadosPessoaisScreen(request, session);
            default -> {
                log.warn("Screen desconhecida: {}", request.screen());
                yield FlowExchangeResponse.stayWithError(request.screen(), "Tela desconhecida.");
            }
        };
    }

    // --- Tela 1: Placa → busca FIPE ---

    private FlowExchangeResponse handlePlacaScreen(FlowExchangeRequest request, WhatsAppFlowSession session) {
        String placa = request.dataAsString("placa");
        if (placa == null || placa.isBlank()) {
            return FlowExchangeResponse.stayWithError(SCREEN_PLACA, "Por favor, informe a placa do veículo.");
        }

        String placaNormalizada = placa.toUpperCase().replace("-", "").strip();
        log.info("Exchange TELA_PLACA: buscando FIPE para placa={}", placaNormalizada);

        WdApiFipeClient.WdApiResponse fipeResponse;
        try {
            fipeResponse = wdApiFipeClient.lookupPlate(placaNormalizada);
        } catch (Exception e) {
            log.error("Erro ao consultar FIPE para placa {}: {}", placaNormalizada, e.getMessage());
            return FlowExchangeResponse.stayWithError(SCREEN_PLACA,
                    "Não foi possível consultar a placa. Um consultor entrará em contato em breve.");
        }

        WdApiFipeClient.FipeEntry bestEntry = findBestFipeEntry(fipeResponse);
        if (bestEntry == null || bestEntry.textoValor() == null) {
            log.warn("FIPE não encontrada para placa={}", placaNormalizada);
            return FlowExchangeResponse.stayWithError(SCREEN_PLACA,
                    "Placa não encontrada na FIPE. Um de nossos consultores entrará em contato para ajudá-lo.");
        }

        BigDecimal fipeValue = parseFipeValue(bestEntry.textoValor());
        String marca  = fipeResponse.marca()  != null ? fipeResponse.marca()  : "";
        String modelo = fipeResponse.modelo() != null ? fipeResponse.modelo() : "";
        String ano    = fipeResponse.anoModelo() != null ? fipeResponse.anoModelo() : "";

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("placa",              placaNormalizada);
        data.put("marca",              marca);
        data.put("modelo",             modelo);
        data.put("ano",                ano);
        data.put("fipe_valor_display", formatBRL(fipeValue));
        data.put("fipe_codigo",        bestEntry.codigoFipe() != null ? bestEntry.codigoFipe() : "");
        data.put("fipe_value",         fipeValue.toPlainString());
        data.put("categorias",         CATEGORY_OPTIONS);
        data.put("usos",               USAGE_OPTIONS);
        data.put("error_message",      "");

        return FlowExchangeResponse.navigateTo(SCREEN_VEICULO, data);
    }

    // --- Tela 2: Dados do veículo → calcula precificação ---

    private FlowExchangeResponse handleVeiculoScreen(FlowExchangeRequest request, WhatsAppFlowSession session) {
        String fipeValueStr = request.dataAsString("fipe_value");
        String categoriaStr = request.dataAsString("categoria");
        String placa        = request.dataAsString("placa");
        String marca        = request.dataAsString("marca");
        String modelo       = request.dataAsString("modelo");
        String ano          = request.dataAsString("ano");
        String fipeCodigo   = request.dataAsString("fipe_codigo");
        String tipoUso      = request.dataAsString("tipo_uso");

        if (fipeValueStr == null || categoriaStr == null) {
            return FlowExchangeResponse.stayWithError(SCREEN_VEICULO,
                    "Dados do veículo incompletos. Por favor, volte e tente novamente.");
        }

        BigDecimal fipeValue;
        VehicleCategory categoria;
        try {
            fipeValue = new BigDecimal(fipeValueStr);
            categoria = VehicleCategory.valueOf(categoriaStr);
        } catch (Exception e) {
            return FlowExchangeResponse.stayWithError(SCREEN_VEICULO,
                    "Categoria ou valor inválidos. Por favor, selecione novamente.");
        }

        UUID unitId   = session.getUnit().getId();
        UUID tenantId = session.getTenant().getId();

        log.info("Exchange TELA_VEICULO: calculando pricing para unitId={}, categoria={}, fipe={}",
                unitId, categoria, fipeValue);

        Optional<PricingRule> ruleOpt = pricingRuleService.findMatchingRule(unitId, categoria, fipeValue);
        if (ruleOpt.isEmpty()) {
            log.warn("Nenhuma regra de precificação para unitId={}, categoria={}, fipe={}",
                    unitId, categoria, fipeValue);
            return FlowExchangeResponse.stayWithError(SCREEN_VEICULO,
                    "Não encontramos uma regra de preço para este veículo. " +
                    "Um consultor entrará em contato para auxiliá-lo.");
        }

        PricingCalculationResult pricing = pricingRuleService.calculatePricing(tenantId, ruleOpt.get(), fipeValue);

        Map<String, Object> data = new LinkedHashMap<>();
        // Dados do veículo (carregados da tela anterior)
        data.put("placa",              placa);
        data.put("marca",              marca);
        data.put("modelo",             modelo);
        data.put("ano",                ano);
        data.put("fipe_valor_display", formatBRL(fipeValue));
        data.put("fipe_value",         fipeValue.toPlainString());
        data.put("fipe_codigo",        fipeCodigo);
        data.put("categoria",          categoriaStr);
        data.put("tipo_uso",           tipoUso);
        // Valores calculados (display)
        data.put("mensalidade_display",    formatBRL(pricing.monthlyFee()));
        data.put("adesao_display",         formatBRL(pricing.adesao()));
        data.put("adesao_desconto_display",formatBRL(pricing.adesaoComDesconto()));
        // Valores brutos (levados adiante para criação da cotação na Etapa 6)
        data.put("mensalidade_raw",        pricing.monthlyFee().toPlainString());
        data.put("participacao_raw",       pricing.participationQuota() != null
                ? pricing.participationQuota().toPlainString() : "0");
        data.put("adesao_raw",             pricing.adesao().toPlainString());
        data.put("adesao_desconto_raw",    pricing.adesaoComDesconto().toPlainString());
        data.put("error_message",          "");

        return FlowExchangeResponse.navigateTo(SCREEN_DADOS_PESSOAIS, data);
    }

    // --- Tela 3: Dados pessoais → monta resumo ---

    private FlowExchangeResponse handleDadosPessoaisScreen(FlowExchangeRequest request, WhatsAppFlowSession session) {
        String nome     = request.dataAsString("nome");
        String cpf      = request.dataAsString("cpf");
        String email    = request.dataAsString("email");
        String telefone = request.dataAsString("telefone");

        if (nome == null || nome.isBlank()) {
            return FlowExchangeResponse.stayWithError(SCREEN_DADOS_PESSOAIS, "Nome é obrigatório.");
        }
        if (email == null || !email.contains("@")) {
            return FlowExchangeResponse.stayWithError(SCREEN_DADOS_PESSOAIS, "E-mail inválido.");
        }
        if (telefone == null || telefone.isBlank()) {
            return FlowExchangeResponse.stayWithError(SCREEN_DADOS_PESSOAIS, "Telefone é obrigatório.");
        }

        // Carrega todos os dados acumulados das telas anteriores para a tela de resumo
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("nome",                  nome);
        data.put("cpf",                   cpf != null ? cpf : "");
        data.put("email",                 email);
        data.put("telefone",              telefone);
        data.put("placa",                 request.dataAsString("placa"));
        data.put("marca",                 request.dataAsString("marca"));
        data.put("modelo",                request.dataAsString("modelo"));
        data.put("ano",                   request.dataAsString("ano"));
        data.put("fipe_valor_display",    request.dataAsString("fipe_valor_display"));
        data.put("fipe_value",            request.dataAsString("fipe_value"));
        data.put("fipe_codigo",           request.dataAsString("fipe_codigo"));
        data.put("categoria",             request.dataAsString("categoria"));
        data.put("tipo_uso",              request.dataAsString("tipo_uso"));
        data.put("mensalidade_display",   request.dataAsString("mensalidade_display"));
        data.put("adesao_display",        request.dataAsString("adesao_display"));
        data.put("adesao_desconto_display", request.dataAsString("adesao_desconto_display"));
        data.put("mensalidade_raw",       request.dataAsString("mensalidade_raw"));
        data.put("participacao_raw",      request.dataAsString("participacao_raw"));
        data.put("adesao_raw",            request.dataAsString("adesao_raw"));
        data.put("adesao_desconto_raw",   request.dataAsString("adesao_desconto_raw"));

        return FlowExchangeResponse.navigateTo(SCREEN_RESUMO, data);
    }

    // --- Helpers ---

    private WdApiFipeClient.FipeEntry findBestFipeEntry(WdApiFipeClient.WdApiResponse response) {
        if (response == null || response.fipe() == null
                || response.fipe().dados() == null || response.fipe().dados().isEmpty()) {
            return null;
        }
        return response.fipe().dados().stream()
                .max(Comparator.comparingInt(WdApiFipeClient.FipeEntry::score))
                .orElse(null);
    }

    private BigDecimal parseFipeValue(String value) {
        if (value == null || value.isBlank()) return BigDecimal.ZERO;
        String cleaned = value.replace("R$", "").replace(" ", "")
                .replace(".", "").replace(",", ".");
        try {
            return new BigDecimal(cleaned);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    private String formatBRL(BigDecimal value) {
        if (value == null) return "R$ 0,00";
        return NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(value);
    }
}
