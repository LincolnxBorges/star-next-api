package br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

@Entity
@Table(name = "pricing_rules")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PricingRule extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private VehicleCategory category;

    @Column(name = "range_min", nullable = false, precision = 12, scale = 2)
    private BigDecimal rangeMin;

    @Column(name = "range_max", nullable = false, precision = 12, scale = 2)
    private BigDecimal rangeMax;

    @Column(name = "monthly_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal monthlyFee;

    /** Adesão: valor fixo cobrado uma vez na entrada. Nulo = regra sem adesão. */
    @Column(name = "adhesion_fee", precision = 10, scale = 2)
    private BigDecimal adhesionFee;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;
}
