package br.com.starprotecaoai.starprotecaoapi.customer.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.ConsentSource;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "customers")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@SQLRestriction("deleted_at IS NULL")
public class Customer extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unit_id", nullable = false)
    private Unit unit;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false)
    private String email;

    @Column(nullable = false, length = 20)
    private String phone;

    @Column(length = 14)
    private String cpf;

    @Column(name = "deleted_at")
    private OffsetDateTime deletedAt;

    /**
     * Preferências de notificação (V55). Espelham as do {@code Seller}, com <b>uma assimetria
     * deliberada no default</b>: e-mail nasce ligado (opt-out) e WhatsApp nasce desligado (opt-in).
     *
     * <p>Não é preciosismo. A Meta só aceita mensagem iniciada pelo negócio via template HSM e
     * <b>exige opt-in</b> para isso; disparar sem consentimento registrado queima a reputação do
     * número da operadora. Já o e-mail é o canal transacional garantido do módulo — desligá-lo por
     * padrão silenciaria avisos de sinistro e de contrato que o associado espera receber.
     */
    @Column(name = "notify_email", nullable = false)
    @Builder.Default
    private boolean notifyEmail = true;

    @Column(name = "notify_whatsapp", nullable = false)
    @Builder.Default
    private boolean notifyWhatsapp = false;

    /** Quando o consentimento de WhatsApp foi dado. Nulo enquanto {@code notifyWhatsapp} for false. */
    @Column(name = "whatsapp_opt_in_at")
    private OffsetDateTime whatsappOptInAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "whatsapp_opt_in_source", length = 40)
    private ConsentSource whatsappOptInSource;

    /** Quando o associado clicou em "Descadastrar" no rodapé de um e-mail. Registro, não regra. */
    @Column(name = "email_opt_out_at")
    private OffsetDateTime emailOptOutAt;

    /**
     * Segredo do link de descadastro. Gerado no construtor porque a coluna é {@code NOT NULL} e
     * <b>não existe fluxo em que o associado escolha o valor</b> — deixá-lo a cargo do default do
     * banco funcionaria no INSERT, mas devolveria {@code null} na entidade recém-salva, que é
     * exatamente o objeto de onde o e-mail de boas-vindas monta o link.
     */
    @Column(name = "unsubscribe_token", nullable = false, unique = true)
    @Builder.Default
    private UUID unsubscribeToken = UUID.randomUUID();

    /**
     * Registra o consentimento de WhatsApp junto com a prova dele — quando e por onde.
     *
     * <p>Um método, e não três setters soltos, porque os três campos só fazem sentido juntos: ligar
     * {@code notifyWhatsapp} sem carimbar a origem produz exatamente o estado que a Meta e a LGPD
     * pedem para evitar, um "sim" que ninguém consegue demonstrar de onde veio.
     */
    public void grantWhatsappConsent(ConsentSource source) {
        this.notifyWhatsapp = true;
        this.whatsappOptInAt = OffsetDateTime.now();
        this.whatsappOptInSource = source;
    }

    /**
     * Revoga o consentimento de WhatsApp.
     *
     * <p>Apaga a prova junto: consentimento revogado não é consentimento antigo — manter a data
     * faria um relatório futuro ler "consentiu em 12/03" para quem já disse não.
     */
    public void revokeWhatsappConsent() {
        this.notifyWhatsapp = false;
        this.whatsappOptInAt = null;
        this.whatsappOptInSource = null;
    }

    @OneToMany(mappedBy = "customer", fetch = FetchType.LAZY)
    @Builder.Default
    private List<CustomerAddress> addresses = new ArrayList<>();
}
