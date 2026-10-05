package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * Corpo do {@code PUT} das taxas de adesão do tenant. Os dois campos são obrigatórios: o {@code PUT}
 * substitui a configuração inteira. Limites iguais aos {@code CHECK}s da V57.
 *
 * @param adhesionRate     percentual da FIPE cobrado como adesão (ex.: 2.00).
 * @param adhesionDiscount percentual de desconto sobre a adesão (ex.: 20.00); 100 zera a adesão.
 */
public record TenantPricingSettingsRequest(

        @NotNull(message = "adhesionRate é obrigatório")
        @DecimalMin(value = "0", message = "adhesionRate não pode ser negativo")
        @DecimalMax(value = "100", message = "adhesionRate não pode passar de 100")
        @Digits(integer = 3, fraction = 2, message = "adhesionRate aceita no máximo 2 casas decimais")
        BigDecimal adhesionRate,

        @NotNull(message = "adhesionDiscount é obrigatório")
        @DecimalMin(value = "0", message = "adhesionDiscount não pode ser negativo")
        @DecimalMax(value = "100", message = "adhesionDiscount não pode passar de 100")
        @Digits(integer = 3, fraction = 2, message = "adhesionDiscount aceita no máximo 2 casas decimais")
        BigDecimal adhesionDiscount
) {}
