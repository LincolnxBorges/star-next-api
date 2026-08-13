package br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;

/**
 * Contato capturado na landing quando o veículo <b>não pôde ser cotado</b>.
 *
 * <h2>Por que uma entidade nova e não uma {@code Quotation}</h2>
 * Em {@link Quotation}, {@code monthlyFee}, {@code adesao}, {@code adesaoComDesconto} e
 * {@code fipeValue} são todos {@code nullable = false} — <b>um lead sem preço não cabe numa cotação</b>.
 * As alternativas foram descartadas no design: tornar o pricing nulável mexe numa entidade que
 * contrato, financeiro e dashboard consomem; gravar zeros envenena dashboard e financeiro.
 *
 * <p>Cobre {@code FIPE_NOT_FOUND} (inclusive "nenhuma regra de preço encontrada"), {@code OVER_LIMIT},
 * {@code NOT_FOUND} e {@code API_ERROR} — os quatro erros com {@code saveAsLead = true}. Só
 * {@code BLACKLISTED} não vira lead, e por bom motivo. De quebra, isso recupera o {@code OVER_LIMIT}:
 * carro acima do limite FIPE é lead qualificado e hoje é descartado.
 *
 * <h2>Contato e veículo são denormalizados de propósito</h2>
 * Nada de FK para {@code Customer}: um lead não qualificado não deve criar associado, e
 * {@code findOrCreateByEmail} colapsaria leads distintos num Customer só. Os campos do veículo são
 * nuláveis porque só {@code OVER_LIMIT} e {@code FIPE_NOT_FOUND} vêm com veículo resolvido —
 * {@code NOT_FOUND} e {@code API_ERROR} não trazem nada além da placa digitada.
 */
@Entity
@Table(name = "leads")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Lead extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    /**
     * Vendedor do round-robin. <b>Nulável de propósito:</b>
     * {@code RoundRobinService.assignNextSeller} lança quando a unidade não tem vendedor ativo na
     * fila, e perder o contato por causa disso derrota o propósito da captura. Lead sem vendedor
     * aparece no painel para qualquer um da unidade atender.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id")
    private Seller seller;

    @Column(name = "customer_name", nullable = false)
    private String customerName;

    @Column(name = "customer_phone", nullable = false, length = 20)
    private String customerPhone;

    @Column(name = "customer_email")
    private String customerEmail;

    @Column(length = 9)
    private String cep;

    private String street;

    @Column(length = 20)
    private String number;

    private String complement;

    private String neighborhood;

    private String city;

    @Column(length = 2)
    private String state;

    @Column(nullable = false, length = 8)
    private String plate;

    /** Por que não deu para cotar. É o que separa "lead a recuperar" de "lead a educar". */
    @Enumerated(EnumType.STRING)
    @Column(name = "lookup_error", nullable = false, length = 20)
    private VehicleLookupError lookupError;

    // --- Veículo: preenchido só quando o lookup chegou a resolvê-lo (OVER_LIMIT / FIPE_NOT_FOUND) ---

    @Column(length = 100)
    private String brand;

    @Column(length = 100)
    private String model;

    @Column(length = 10)
    private String year;

    @Column(name = "fipe_value", precision = 12, scale = 2)
    private BigDecimal fipeValue;

    @Column(name = "fipe_code", length = 20)
    private String fipeCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private LeadStatus status = LeadStatus.NOVO;

    /** Obrigatório na transição para {@code DESCARTADO} — espelha {@code Quotation.rejectionReason}. */
    @Column(name = "discard_reason")
    private String discardReason;

    /**
     * Mesma semântica de {@code Quotation.source} — ver {@link QuotationSource}. Um lead sempre nasce do
     * funil público hoje, mas o campo existe para que a origem continue legível se outro canal passar a
     * capturar lead (WhatsApp Flows já tem o mesmo ponto de falha de lookup).
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private QuotationSource source = QuotationSource.MANUAL;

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
