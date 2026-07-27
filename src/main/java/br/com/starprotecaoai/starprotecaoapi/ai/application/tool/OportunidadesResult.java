package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Oportunidades de fechamento: cotações APROVADAS (prontas p/ converter) + PENDENTES a expirar, por urgência
 * (vencimento mais próximo primeiro). {@code maisDisponiveis} sinaliza que há mais além do limite (sem corte
 * silencioso). Nomes/números vêm do JSON (render determinístico).
 *
 * @param retornadas      quantidade nesta resposta
 * @param maisDisponiveis true se havia mais oportunidades além do limite retornado
 * @param items           oportunidades, mais urgentes primeiro
 */
public record OportunidadesResult(int retornadas, boolean maisDisponiveis, List<Item> items) {

    /**
     * @param quotationId      id (para converter_cotacao depois)
     * @param customerName     associado
     * @param vehiclePlate     placa
     * @param monthlyFee       mensalidade
     * @param status           PENDING (a expirar) ou APPROVED (pronta p/ converter)
     * @param expiresAt        expiração
     * @param diasParaExpirar  dias até expirar (0 = expira hoje; a query já exclui as expiradas)
     */
    public record Item(
            String quotationId,
            String customerName,
            String vehiclePlate,
            BigDecimal monthlyFee,
            String status,
            OffsetDateTime expiresAt,
            long diasParaExpirar
    ) {
    }
}
