package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor,
    String customDomain,
    @Size(max = 18) String cnpj,
    @Size(max = 20) String phone,
    @Size(max = 255) String email,
    String addressStreet,
    String addressNumber,
    String addressComplement,
    String addressNeighborhood,
    String addressCity,
    @Size(max = 2) String addressState,
    @Size(max = 9) String addressCep,
    @Size(max = 255) String emailFromAddress,
    @Size(max = 255) String emailFromName,
    Boolean active,
    // WhatsApp Flows — configurado pelo OWNER no painel self-service
    @Size(max = 64) String whatsappWabaId,
    @Size(max = 64) String whatsappFlowId,
    String whatsappAccessToken,
    @Size(max = 255) String whatsappAppSecret
) {}
