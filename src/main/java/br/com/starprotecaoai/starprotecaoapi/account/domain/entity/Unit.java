package br.com.starprotecaoai.starprotecaoapi.account.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "units")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Unit extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Column(nullable = false)
    private String slug;

    @Column(nullable = false)
    private String name;

    private String address;
    private String city;

    @Column(length = 2)
    private String state;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
