package br.com.starprotecaoai.starprotecaoapi.seller.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "round_robin_configs")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RoundRobinConfig extends BaseEntity {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false, unique = true)
    private Unit unit;

    @Column(name = "pending_lead_limit")
    private Integer pendingLeadLimit;

    @Column(name = "skip_overloaded", nullable = false)
    @Builder.Default
    private boolean skipOverloaded = true;
}
