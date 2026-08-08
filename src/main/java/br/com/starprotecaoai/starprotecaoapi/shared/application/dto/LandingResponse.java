package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import java.util.UUID;

/**
 * Tudo que a landing pública precisa para se montar, numa chamada. Substitui o
 * {@code UnitPublicResponse} (que só trazia branding) e é a razão de a página não precisar de
 * <b>nenhum campo de conteúdo por cliente</b>: ela se monta do cadastro que o tenant já preencheu no
 * onboarding.
 *
 * <h2>⚠️ Allowlist explícita — nunca serialize a entidade</h2>
 * {@code Tenant} carrega {@code whatsappAccessToken} e {@code whatsappAppSecret}
 * ({@code @Convert} com {@code EncryptedStringConverter}). Devolver a entidade num endpoint público
 * seria <b>vazamento de credencial</b>, ainda que cifrada. Cada campo abaixo está escrito um a um de
 * propósito: adicionar campo aqui é decisão consciente, não consequência de um getter novo na
 * entidade. O precedente é o {@code TenantResponse} autenticado, que expõe
 * {@code whatsappAccessTokenConfigured: boolean} em vez do token.
 *
 * <p>Isto <b>amplia deliberadamente</b> o que é público em relação ao antigo
 * {@code UnitPublicResponse}: CNPJ, telefone, e-mail e endereço da empresa são dados de <b>pessoa
 * jurídica</b>, do tipo que qualquer empresa publica no rodapé do próprio site. Exposição aceitável e
 * intencional. <b>Nenhum dado de associado ({@code Customer}) entra aqui, em nenhuma hipótese.</b>
 *
 * <p>Todos os campos além de id/slug/name são <b>nuláveis</b>: o template degrada em silêncio — sem
 * CNPJ o rodapé encolhe, sem telefone o CTA secundário some. Nada de placeholder visível.
 */
public record LandingResponse(
        UnitInfo unit,
        TenantInfo tenant,
        AnalyticsInfo analytics
) {
    /**
     * {@code city} + {@code name} viram a headline regional ("Proteção veicular em Sorocaba").
     *
     * <p>{@code phone} e {@code email} já vêm <b>resolvidos</b>: a unidade quando preenchida, senão o
     * contato do tenant. O fallback é feito no servidor de propósito — se fosse do front, cada tela que
     * exibisse contato precisaria lembrar da regra, e uma delas esqueceria.
     */
    public record UnitInfo(UUID id, String slug, String name,
                           String address, String city, String state,
                           String phone, String email) {}

    public record TenantInfo(UUID id, String name, String logoUrl, String primaryColor,
                             String cnpj, String phone, String email, AddressInfo address) {}

    public record AddressInfo(String street, String number, String complement,
                              String neighborhood, String city, String state, String cep) {}

    /**
     * Pixel de anúncio do cliente. O front <b>não pode dispará-lo antes do aceite do banner de
     * cookies</b> — pixel de terceiro grava cookie, e o consentimento é requisito de lançamento, não
     * item em aberto.
     */
    public record AnalyticsInfo(String metaPixelId, String gaMeasurementId) {}
}
