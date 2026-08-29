package br.com.starprotecaoai.starprotecaoapi.notification.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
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

    /**
     * O mapa inteiro do tenant — no máximo 8 linhas, uma por {@code NotificationType}. Sem paginação
     * de propósito: a UNIQUE {@code (tenant_id, notification_type)} limita a coleção ao tamanho do enum.
     */
    List<TenantWhatsAppTemplate> findAllByTenantIdOrderByNotificationType(UUID tenantId);

    /**
     * O finder do cadastro. Note que a chave é {@code (tenant, tipo)} e não o {@code id}: é a chave
     * natural — a mesma da UNIQUE — e buscar por {@code id} solto seria IDOR cross-tenant, já que o
     * {@code validateAccess} valida o tenant do <b>path</b>, não a dona da linha.
     */
    Optional<TenantWhatsAppTemplate> findByTenantIdAndNotificationType(
            UUID tenantId, NotificationType notificationType);

    void deleteByTenantIdAndNotificationType(UUID tenantId, NotificationType notificationType);
}
