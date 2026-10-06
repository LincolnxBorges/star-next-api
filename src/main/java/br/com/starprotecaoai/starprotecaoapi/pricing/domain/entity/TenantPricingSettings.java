package br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * Taxa de participação e desconto da adesão de um tenant, em percentual. No máximo uma linha por tenant
 * (UNIQUE da V57); sem linha, valem as constantes de {@code PricingDefaults}.
 */
@Entity
@Table(name = "tenant_pricing_settings")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TenantPricingSettings extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false, unique = true)
    private Tenant tenant;

    /** Percentual da FIPE que o associado paga como participação no sinistro (ex.: 2.00 = 2%). */
    @Column(name = "participation_rate", nullable = false, precision = 5, scale = 2)
    private BigDecimal participationRate;

    /** Percentual de desconto sobre a adesão fixa da regra de preço (ex.: 20.00 = 20%). 100 zera a adesão. */
    @Column(name = "adhesion_discount", nullable = false, precision = 5, scale = 2)
    private BigDecimal adhesionDiscount;
}
