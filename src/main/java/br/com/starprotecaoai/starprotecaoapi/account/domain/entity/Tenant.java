package br.com.starprotecaoai.starprotecaoapi.account.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.shared.security.EncryptedStringConverter;
import jakarta.persistence.*;
import lombok.*;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "tenants")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Tenant extends BaseEntity {

    @Column(nullable = false, unique = true)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(name = "logo_url")
    private String logoUrl;

    @Column(name = "primary_color", length = 7)
    private String primaryColor;

    @Column(name = "custom_domain", unique = true)
    private String customDomain;

    @Column(length = 18)
    private String cnpj;

    @Column(length = 20)
    private String phone;

    @Column(length = 255)
    private String email;

    @Column(name = "address_street")
    private String addressStreet;

    @Column(name = "address_number", length = 20)
    private String addressNumber;

    @Column(name = "address_complement", length = 100)
    private String addressComplement;

    @Column(name = "address_neighborhood", length = 100)
    private String addressNeighborhood;

    @Column(name = "address_city", length = 100)
    private String addressCity;

    @Column(name = "address_state", length = 2)
    private String addressState;

    @Column(name = "address_cep", length = 9)
    private String addressCep;

    @Column(name = "email_from_address")
    private String emailFromAddress;

    @Column(name = "email_from_name")
    private String emailFromName;

    @Column(name = "whatsapp_waba_id", length = 64)
    private String whatsappWabaId;

    @Column(name = "whatsapp_flow_id", length = 64)
    private String whatsappFlowId;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "whatsapp_access_token", columnDefinition = "TEXT")
    private String whatsappAccessToken;

    @Convert(converter = EncryptedStringConverter.class)
    @Column(name = "whatsapp_app_secret", columnDefinition = "TEXT")
    private String whatsappAppSecret;

    /**
     * Pixel de anúncio da landing pública — <b>um por cliente</b>, porque cada operadora roda o próprio
     * anúncio e precisa medir a própria conversão.
     *
     * <p>É <b>config, não conteúdo</b>: não contradiz o princípio de "zero campo de conteúdo" da
     * landing, que se monta inteira a partir do cadastro existente.
     *
     * <p>⚠️ O que estes dois campos arrastam: pixel de terceiro grava cookie, então o
     * <b>consentimento LGPD deixa de ser opcional</b> e vira requisito de lançamento — banner que
     * bloqueia o disparo até o aceite. As duas coisas não se separam: sem banner, não sobe pixel.
     */
    @Column(name = "meta_pixel_id", length = 32)
    private String metaPixelId;

    @Column(name = "ga_measurement_id", length = 32)
    private String gaMeasurementId;

    @Column(name = "owner_id", nullable = false)
    private UUID ownerId;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<Unit> units = new ArrayList<>();

    @OneToMany(mappedBy = "tenant", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<UserTenantRole> members = new ArrayList<>();
}
