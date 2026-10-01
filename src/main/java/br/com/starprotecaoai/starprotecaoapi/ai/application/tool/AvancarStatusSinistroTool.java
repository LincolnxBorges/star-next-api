package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Tool DRAFT "move o sinistro no fluxo" — ABERTO→EM_ANALISE→APROVADO/NEGADO→PAGO. NÃO commita: espelha as
 * validações do {@code SinistroService.updateStatus} (mesma máquina de estados + campos exigidos por destino)
 * e devolve uma ação proposta que o humano confirma no {@code ChangeSinistroStatusDialog} → PUT status no
 * endpoint já validado (que revalida a transição de fato e seta {@code paidAt}). Alucinação de parâmetro vira,
 * no pior caso, um dialog pré-preenchido errado que o humano corrige — nunca status gravado errado.
 *
 * <p><b>RBAC/isolamento:</b> {OWNER,ADMIN,MANAGER} espelha o {@code PUT /status} (SELLER não movimenta
 * sinistro) — logo o escopo nunca é de SELLER e carregar por {@code findByIdAndUnitId} (unit-scoped) basta,
 * como na {@code RegistrarPagamentoTool}. Fora do escopo/inexistente → mesma recusa (não vaza existência).
 *
 * <p><b>Referência:</b> aceita o id (UUID) ou o nº {@code SIN-YYYY-NNNN} — o usuário fala pelo nº, e o modelo
 * repassava o nº como id ("Id de sinistro inválido" no smoke). Mesma resolução do {@code NavegarTool}.
 */
@Component
@RequiredArgsConstructor
public class AvancarStatusSinistroTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "avancar_status_sinistro",
            "Propõe avançar um sinistro no fluxo (ABERTO→EM_ANALISE→APROVADO/NEGADO→PAGO) — ação de escrita: "
                    + "devolve um rascunho que o usuário confirma na tela, não executa sozinha. Use quando pedirem "
                    + "para mover/analisar/aprovar/negar/pagar um sinistro. Parâmetro sinistroId: o nº do sinistro "
                    + "(SIN-YYYY-NNNN) como o usuário disse, ou o id. Parâmetro targetStatus deve ser um de: "
                    + "EM_ANALISE, APROVADO, NEGADO, PAGO. Ao APROVAR informe approvedAmount; ao NEGAR informe reason.",
            Set.of("OWNER", "ADMIN", "MANAGER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.DRAFT,
            4_000,
            Duration.ofSeconds(30));

    private static final Pattern CLAIM_NUMBER = Pattern.compile("SIN-\\d{4}-\\d+");

    private final SinistroRepository sinistroRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return AvancarStatusSinistroParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa customer (LAZY) para o nome do associado no draft
    public Object execute(DataScope scope, Object paramsObj) {
        AvancarStatusSinistroParams params = (AvancarStatusSinistroParams) paramsObj;

        String ref = params.sinistroId() == null ? "" : params.sinistroId().trim().toUpperCase();
        UUID sinistroId = parseUuid(ref);
        if (sinistroId == null && !CLAIM_NUMBER.matcher(ref).matches()) {
            return AvancarStatusSinistroResult.refuse(
                    "Referência de sinistro inválida. Informe o nº (SIN-YYYY-NNNN).");
        }

        SinistroStatus target = parseStatus(params.targetStatus());
        if (target == null) {
            return AvancarStatusSinistroResult.refuse(
                    "Status-alvo inválido. Use EM_ANALISE, APROVADO, NEGADO ou PAGO.");
        }

        Optional<Sinistro> found = sinistroId != null
                ? sinistroRepository.findByIdAndUnitId(sinistroId, scope.unitId())
                : sinistroRepository.findByClaimNumberAndUnitId(ref, scope.unitId());
        if (found.isEmpty()) {
            return AvancarStatusSinistroResult.refuse("Não encontrei esse sinistro no seu escopo.");
        }

        Sinistro sinistro = found.get();
        SinistroStatus current = sinistro.getStatus();

        // Mesma máquina de estados do SinistroService.validateStatusTransition — recusa e explica em vez de lançar.
        if (!isValidTransition(current, target)) {
            return AvancarStatusSinistroResult.refuse(
                    "Não dá para mover de " + current + " para " + target + ". "
                            + describeAllowed(current));
        }

        // Campos exigidos por destino (espelha o switch do updateStatus): APROVADO→valor, NEGADO→motivo.
        BigDecimal approvedAmount = null;
        String denialReason = null;
        if (target == SinistroStatus.APROVADO) {
            approvedAmount = parseAmount(params.approvedAmount());
            if (approvedAmount == null || approvedAmount.signum() <= 0) {
                return AvancarStatusSinistroResult.refuse(
                        "Para aprovar, informe o valor aprovado (maior que zero).");
            }
        } else if (target == SinistroStatus.NEGADO) {
            if (params.reason() == null || params.reason().isBlank()) {
                return AvancarStatusSinistroResult.refuse("Para negar, informe o motivo da negação.");
            }
            denialReason = params.reason().trim();
        }

        String customerName = sinistro.getCustomer() != null ? sinistro.getCustomer().getName() : null;

        return AvancarStatusSinistroResult.draft(new AvancarStatusSinistroResult.Draft(
                "advance_sinistro_status",
                sinistro.getId().toString(),
                sinistro.getClaimNumber(),
                customerName,
                current.name(),
                target.name(),
                approvedAmount,
                denialReason,
                "ChangeSinistroStatusDialog"));
    }

    private static boolean isValidTransition(SinistroStatus current, SinistroStatus target) {
        return switch (current) {
            case ABERTO -> target == SinistroStatus.EM_ANALISE;
            case EM_ANALISE -> target == SinistroStatus.APROVADO || target == SinistroStatus.NEGADO;
            case APROVADO -> target == SinistroStatus.PAGO;
            default -> false;
        };
    }

    private static String describeAllowed(SinistroStatus current) {
        return switch (current) {
            case ABERTO -> "De ABERTO só é possível ir para EM_ANALISE.";
            case EM_ANALISE -> "De EM_ANALISE só é possível ir para APROVADO ou NEGADO.";
            case APROVADO -> "De APROVADO só é possível ir para PAGO.";
            default -> "Esse sinistro já está encerrado.";
        };
    }

    private static UUID parseUuid(String raw) {
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static SinistroStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return SinistroStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * Parse tolerante de dinheiro pt-BR/US → BigDecimal (inválido → null). Regra: quando há os dois separadores,
     * o ÚLTIMO é o decimal e o outro é milhar ("5.000,00"=5000,00; "5,000.00"=5000.00). Só vírgula ⇒ decimal
     * ("5000,00"). Só ponto ⇒ é milhar se houver vários pontos OU o único grupo final tiver 3 dígitos
     * ("5.000"=5000, "1.234.567"=1234567); senão é decimal ("5000.00"=5000). Cobre também "R$ 5.000".
     */
    private static BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String cleaned = raw.trim().replaceAll("[^0-9.,]", "");
        if (cleaned.isEmpty()) {
            return null;
        }

        boolean hasComma = cleaned.indexOf(',') >= 0;
        boolean hasDot = cleaned.indexOf('.') >= 0;
        String normalized;
        if (hasComma && hasDot) {
            char decimalSep = cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.') ? ',' : '.';
            char thousandSep = decimalSep == ',' ? '.' : ',';
            normalized = cleaned.replace(String.valueOf(thousandSep), "").replace(decimalSep, '.');
        } else if (hasComma) {
            normalized = cleaned.replace(',', '.'); // vírgula = decimal (pt-BR)
        } else if (hasDot) {
            int lastDot = cleaned.lastIndexOf('.');
            boolean singleDot = cleaned.indexOf('.') == lastDot;
            String lastGroup = cleaned.substring(lastDot + 1);
            // Vários pontos, ou ponto único seguido de exatamente 3 dígitos ⇒ separador de milhar (não decimal).
            normalized = (!singleDot || lastGroup.length() == 3) ? cleaned.replace(".", "") : cleaned;
        } else {
            normalized = cleaned;
        }
        try {
            return new BigDecimal(normalized);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
