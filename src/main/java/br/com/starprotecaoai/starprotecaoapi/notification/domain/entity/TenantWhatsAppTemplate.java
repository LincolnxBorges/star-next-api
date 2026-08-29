package br.com.starprotecaoai.starprotecaoapi.notification.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

/**
 * O template HSM aprovado na WABA de um tenant para um determinado gatilho.
 *
 * <p>Sem uma linha aqui, o canal WhatsApp daquele tipo <b>não entrega</b> — a Meta rejeita texto livre
 * fora da janela de 24h (erro 131047), e o único caminho suportado para iniciar conversa é um template
 * aprovado. O cadastro é por tenant porque a aprovação é por WABA.
 */
@Entity
@Table(name = "tenant_whatsapp_templates")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TenantWhatsAppTemplate extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "tenant_id", nullable = false)
    private Tenant tenant;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, length = 40)
    private NotificationType notificationType;

    /** Nome exatamente como aprovado no Business Manager do tenant. */
    @Column(name = "template_name", nullable = false, length = 120)
    private String templateName;

    @Column(name = "language_code", nullable = false, length = 10)
    @Builder.Default
    private String languageCode = "pt_BR";

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;
}
