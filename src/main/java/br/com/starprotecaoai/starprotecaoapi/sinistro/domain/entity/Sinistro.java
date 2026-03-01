package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import jakarta.persistence.*;
import lombok.*;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "sinistros")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Sinistro extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "contract_id", nullable = false)
    private Contract contract;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "vehicle_id", nullable = false)
    private Vehicle vehicle;

    @Column(name = "claim_number", nullable = false, length = 20)
    private String claimNumber;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private SinistroType type;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private SinistroStatus status = SinistroStatus.ABERTO;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "occurred_at", nullable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "police_report_number", length = 50)
    private String policeReportNumber;

    @Column(name = "estimated_amount", precision = 12, scale = 2)
    private BigDecimal estimatedAmount;

    @Column(name = "approved_amount", precision = 12, scale = 2)
    private BigDecimal approvedAmount;

    @Column(name = "denial_reason", length = 500)
    private String denialReason;

    @Column(name = "paid_at")
    private OffsetDateTime paidAt;
}
