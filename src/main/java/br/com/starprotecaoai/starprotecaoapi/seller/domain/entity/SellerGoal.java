package br.com.starprotecaoai.starprotecaoapi.seller.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "seller_goals")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class SellerGoal extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "seller_id", nullable = false)
    private Seller seller;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(nullable = false)
    private int month;

    @Column(nullable = false)
    private int year;

    @Column(name = "target_accepted", nullable = false)
    private int targetAccepted;
}
