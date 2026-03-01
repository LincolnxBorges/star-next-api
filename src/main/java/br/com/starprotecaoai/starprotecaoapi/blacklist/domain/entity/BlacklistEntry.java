package br.com.starprotecaoai.starprotecaoapi.blacklist.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "blacklist_entries")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class BlacklistEntry extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Column(nullable = false, length = 100)
    private String brand;

    @Column(length = 100)
    private String model;

    @Column(nullable = false)
    @Builder.Default
    private String reason = "Nao trabalhamos com este veiculo";

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private boolean active = true;
}
