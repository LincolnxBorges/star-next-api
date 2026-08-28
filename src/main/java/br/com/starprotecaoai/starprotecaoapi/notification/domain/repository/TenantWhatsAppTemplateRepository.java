package br.com.starprotecaoai.starprotecaoapi.notification.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantWhatsAppTemplateRepository extends JpaRepository<TenantWhatsAppTemplate, UUID> {

    /**
     * Escopado por tenant por definição: um template aprovado na WABA de uma operadora não existe na
     * WABA de outra. Buscar só por {@code notificationType} seria vazamento de configuração entre
     * tenants <b>e</b> um envio que a Meta rejeitaria.
     */
    Optional<TenantWhatsAppTemplate> findByTenantIdAndNotificationTypeAndActiveTrue(
            UUID tenantId, NotificationType notificationType);
}
