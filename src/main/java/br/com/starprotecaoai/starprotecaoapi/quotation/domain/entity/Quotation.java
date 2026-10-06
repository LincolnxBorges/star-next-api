package br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "quotations")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Quotation extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id", nullable = false)
    private Seller seller;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private QuotationStatus status = QuotationStatus.PENDING;

    @Column(name = "monthly_fee", nullable = false, precision = 10, scale = 2)
    private BigDecimal monthlyFee;

    /** Adesão cheia (valor fixo da regra ou do preço manual). {@code null} = cotação sem adesão. */
    @Column(name = "adhesion_fee", precision = 10, scale = 2)
    private BigDecimal adhesionFee;

    /**
     * Adesão com o desconto do tenant — o que se cobra na entrada (lançamento {@code ADESAO}).
     * {@code null} junto com {@code adhesionFee}. Antes da V59 guardava FIPE x taxa x (1 - desconto).
     */
    @Column(name = "adhesion_fee_discounted", precision = 10, scale = 2)
    private BigDecimal adhesionFeeDiscounted;

    /** Participação estimada: FIPE da cotação x {@code participationRate}. Paga no sinistro, sem desconto. */
    @Column(name = "participation_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal participationAmount;

    @Column(name = "fipe_value", nullable = false, precision = 12, scale = 2)
    private BigDecimal fipeValue;

    /** Taxa de participação (% da FIPE) usada no cálculo. {@code null} em cotações anteriores à V58. */
    @Column(name = "participation_rate", precision = 5, scale = 2)
    private BigDecimal participationRate;

    /** Desconto (%) sobre a adesão usado no cálculo. {@code null} em cotações anteriores à V58. */
    @Column(name = "adhesion_discount", precision = 5, scale = 2)
    private BigDecimal adhesionDiscount;

    private String notes;

    @Column(name = "rejection_reason")
    private String rejectionReason;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;

    /**
     * Por onde a cotação entrou. Observabilidade do funil, não analytics — ver {@link QuotationSource}.
     * Default {@code MANUAL} porque é o que descreve as linhas anteriores à coluna.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private QuotationSource source = QuotationSource.MANUAL;

    // Parâmetros de campanha, preenchidos só quando a origem é tráfego pago. Nuláveis: a maioria das
    // cotações não vem de anúncio, e string vazia mentiria sobre isso.
    @Column(name = "utm_source", length = 100)
    private String utmSource;

    @Column(name = "utm_medium", length = 100)
    private String utmMedium;

    @Column(name = "utm_campaign", length = 100)
    private String utmCampaign;

    @Column(name = "utm_content", length = 100)
    private String utmContent;

    @Column(name = "utm_term", length = 100)
    private String utmTerm;
}
