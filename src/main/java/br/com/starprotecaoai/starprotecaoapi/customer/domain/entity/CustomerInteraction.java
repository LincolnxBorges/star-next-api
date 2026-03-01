package br.com.starprotecaoai.starprotecaoapi.customer.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionResult;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "customer_interactions")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CustomerInteraction {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "author_id", nullable = false)
    private UUID authorId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private InteractionType type;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private InteractionResult result;

    private String description;

    @Column(name = "scheduled_follow_up")
    private OffsetDateTime scheduledFollowUp;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
