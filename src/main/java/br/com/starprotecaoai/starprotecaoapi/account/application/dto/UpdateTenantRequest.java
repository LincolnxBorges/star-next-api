package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.HostnameRules;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor,
    // O valor alimenta a allowlist de CORS (TenantCorsOriginRegistry), então formato aqui é questão de
    // segurança, não de estética: vírgula, curinga, esquema ou porta viram origin indevida. A alternativa
    // "^$" é obrigatória — @Pattern ignora null mas NÃO ignora string vazia, e "" é o contrato do painel
    // para limpar o domínio; sem ela, ninguém mais conseguiria remover um domínio já cadastrado.
    @Size(max = HostnameRules.MAX_LENGTH)
    @Pattern(regexp = "^$|^" + HostnameRules.HOSTNAME_REGEX + "$",
             message = "Domínio inválido: informe apenas o host (ex.: cliente.com.br), sem protocolo, porta, caminho ou curinga")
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
    // Pixel de anúncio da landing pública — cada cliente com o seu, configurado pelo OWNER.
    // Não são segredo (o id vai no HTML da página), então vão e voltam em claro, ao contrário do
    // whatsappAccessToken. String vazia limpa o campo, como nos demais.
    @Size(max = 32) String metaPixelId,
    @Size(max = 32) String gaMeasurementId,
    // WhatsApp Flows — configurado pelo OWNER no painel self-service
    @Size(max = 64) String whatsappWabaId,
    @Size(max = 64) String whatsappFlowId,
    String whatsappAccessToken,
    @Size(max = 255) String whatsappAppSecret
) {}
