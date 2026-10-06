package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Corpo do {@code PUT} das taxas de preço do tenant. Os dois campos são obrigatórios: o {@code PUT}
 * substitui a configuração inteira. Limites iguais aos {@code CHECK}s da V57.
 *
 * @param participationRate percentual da FIPE pago como participação no sinistro (ex.: 2.00).
 * @param adhesionDiscount  percentual de desconto sobre a adesão fixa (ex.: 20.00); 100 zera a adesão.
 */
public record TenantPricingSettingsRequest(

        @NotNull(message = "participationRate é obrigatório")
        @DecimalMin(value = "0", message = "participationRate não pode ser negativo")
        @DecimalMax(value = "100", message = "participationRate não pode passar de 100")
        @Digits(integer = 3, fraction = 2, message = "participationRate aceita no máximo 2 casas decimais")
        BigDecimal participationRate,

        @NotNull(message = "adhesionDiscount é obrigatório")
        @DecimalMin(value = "0", message = "adhesionDiscount não pode ser negativo")
        @DecimalMax(value = "100", message = "adhesionDiscount não pode passar de 100")
        @Digits(integer = 3, fraction = 2, message = "adhesionDiscount aceita no máximo 2 casas decimais")
        BigDecimal adhesionDiscount
) {}
