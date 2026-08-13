package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.HostnameRules;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Payload de atualização do tenant, compartilhado por dois endpoints com poderes diferentes:
 * {@code PUT /api/v1/tenants/{id}} (OWNER) e {@code PUT /api/v1/admin/tenants/{id}} (PLATFORM_ADMIN).
 *
 * <p>Dois campos são <b>exclusivos do PLATFORM_ADMIN</b> e ficam marcados abaixo: o {@code update} do
 * OWNER os ignora. Está escrito aqui porque a assimetria não é visível de dentro do DTO — e foi
 * exatamente isso que fez 14 campos serem descartados em silêncio até esta correção.
 */
public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor,
    // ⚠️ SOMENTE PLATFORM_ADMIN — o update() do OWNER ignora este campo. Trocar o domínio exige DNS e
    // certificado que só a plataforma provisiona, e um valor errado tira o OWNER do próprio painel.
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
    @Size(max = 255)
    @Pattern(regexp = "^$|^[^\\s<>,;]+@[^\\s<>,;]+\\.[^\\s<>,;]+$", message = "E-mail inválido")
    String email,
    String addressStreet,
    String addressNumber,
    String addressComplement,
    String addressNeighborhood,
    String addressCity,
    @Size(max = 2) String addressState,
    @Size(max = 9) String addressCep,
    // @Email não é cosmético aqui: este valor vai INTERPOLADO no header `from` do envio
    // (EmailService.resolveFrom monta `Nome <endereço>`), e desde que o OWNER passou a poder gravá-lo
    // um valor com CRLF ou `<`/`>` seria injeção de header. A alternativa "^$" mantém o contrato de
    // limpar o campo com string vazia — @Email reprova "" mas ignora null.
    @Size(max = 255)
    @Pattern(regexp = "^$|^[^\\s<>,;]+@[^\\s<>,;]+\\.[^\\s<>,;]+$",
             message = "E-mail de remetente inválido")
    String emailFromAddress,
    // Também é interpolado no header `from`, antes do endereço — mesma superfície de injeção.
    @Size(max = 255)
    @Pattern(regexp = "^[^<>\\r\\n]*$", message = "Nome de remetente não pode conter <, > ou quebra de linha")
    String emailFromName,
    // ⚠️ SOMENTE PLATFORM_ADMIN — desativar o próprio tenant é auto-bloqueio sem volta: o update() do
    // OWNER carrega por findByIdAndActive(id, true) e ele não conseguiria reverter.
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
