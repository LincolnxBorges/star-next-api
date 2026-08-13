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

    /**
     * Contato <b>da filial</b>, exibido na landing daquela unidade.
     *
     * <p>Nuláveis com fallback para o tenant: numa rede regional, cair no telefone do tenant significa
     * mandar quem está em Sorocaba ligar para a matriz — contato errado justamente na página de
     * conversão. Quem não preencher continua com o comportamento antigo, que é o que faz este campo
     * poder ser nulo em vez de obrigatório.
     */
    @Column(length = 20)
    private String phone;

    @Column(length = 255)
    private String email;

    /**
     * Pixel de anúncio <b>desta filial</b>, com o tenant como fallback — mesmo padrão de
     * {@code phone}/{@code email} logo acima.
     *
     * <p>Cada filial pode rodar o próprio anúncio. Com um pixel só por operadora, o custo por lead de
     * cada unidade fica indistinguível e o público de remarketing mistura cidades diferentes — a rede
     * de Sorocaba pagando para reimpactar quem visitou a página de Bauru.
     *
     * <p>Quem não preencher herda o da operadora, e é por isso que o campo é nulável em vez de
     * obrigatório.
     */
    @Column(name = "meta_pixel_id", length = 32)
    private String metaPixelId;

    @Column(name = "ga_measurement_id", length = 32)
    private String gaMeasurementId;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "whatsapp_phone_number_id", length = 64)
    private String whatsappPhoneNumberId;

    @Column(name = "whatsapp_enabled", nullable = false)
    @Builder.Default
    private boolean whatsappEnabled = false;
}
