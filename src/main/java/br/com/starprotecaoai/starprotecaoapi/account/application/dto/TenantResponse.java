package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TenantResponse(
    UUID id,
    String slug,
    String name,
    String logoUrl,
    String primaryColor,
    String customDomain,
    String cnpj,
    String phone,
    String email,
    String addressStreet,
    String addressNumber,
    String addressComplement,
    String addressNeighborhood,
    String addressCity,
    String addressState,
    String addressCep,
    String emailFromAddress,
    String emailFromName,
    UUID ownerId,
    boolean active,
    OffsetDateTime createdAt,
    // Pixel de anúncio da landing (config pública por natureza — o id aparece no HTML da página)
    String metaPixelId,
    String gaMeasurementId,
    // WhatsApp Flows config (credentials nunca expostas — apenas flags de configuração)
    String whatsappWabaId,
    String whatsappFlowId,
    boolean whatsappAccessTokenConfigured,
    boolean whatsappAppSecretConfigured
) {}
