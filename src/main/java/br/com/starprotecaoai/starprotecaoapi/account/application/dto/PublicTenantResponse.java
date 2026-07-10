package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.util.UUID;

/**
 * Projeção pública (sem autenticação) do Tenant — apenas os campos de branding/white-label que uma
 * página de login/landing precisa. Deliberadamente NÃO expõe PII/dados de negócio do {@link TenantResponse}
 * (CNPJ, telefone, e-mail, endereço, ownerId, config de WhatsApp), que só devem sair em rotas autenticadas.
 * Usada pelos endpoints públicos {@code /tenants/slug/**} e {@code /tenants/domain/**}.
 */
public record PublicTenantResponse(
    UUID id,
    String slug,
    String name,
    String logoUrl,
    String primaryColor,
    String customDomain
) {}
