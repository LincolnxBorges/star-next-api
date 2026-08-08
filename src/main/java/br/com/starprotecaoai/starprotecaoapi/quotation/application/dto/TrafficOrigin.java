package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.blankToNull;

/**
 * Origem de uma cotação/lead, montada pelo <b>ponto de entrada</b> e passada ao service.
 *
 * <h2>Por que {@code source} não entra em nenhum DTO de request</h2>
 * Se a origem viesse no corpo, um vendedor poderia carimbar a própria cotação manual como
 * {@code LANDING_PUBLICA} e inflar o resultado da campanha — e o campo existe justamente para dizer a
 * verdade sobre o funil. Quem sabe a origem é o endpoint que atendeu a requisição, não quem a enviou.
 * Por isso as fábricas abaixo: cada caminho declara a sua e não há como um cliente escolher.
 *
 * <p>Os <b>UTM</b> são o oposto: só o navegador conhece a query string do anúncio, então eles vêm do
 * cliente mesmo. São dados de campanha, não de autorização — o pior caso de um valor forjado é sujar o
 * relatório do próprio tenant. Ainda assim entram limitados ({@code @Size(max = 100)} no DTO público) e
 * normalizados aqui, porque string vazia mentiria dizendo "veio de campanha sem nome".
 */
public record TrafficOrigin(
        QuotationSource source,
        String utmSource,
        String utmMedium,
        String utmCampaign,
        String utmContent,
        String utmTerm
) {
    /** Digitada no painel por um humano. */
    public static TrafficOrigin manual() {
        return new TrafficOrigin(QuotationSource.MANUAL, null, null, null, null, null);
    }

    /** Cotação self-service concluída por WhatsApp Flows — não há query string ali. */
    public static TrafficOrigin whatsappFlow() {
        return new TrafficOrigin(QuotationSource.WHATSAPP_FLOW, null, null, null, null, null);
    }

    /** Formulário da landing pública, com os UTM que o navegador trouxe da URL do anúncio. */
    public static TrafficOrigin landing(String utmSource, String utmMedium, String utmCampaign,
                                        String utmContent, String utmTerm) {
        return new TrafficOrigin(QuotationSource.LANDING_PUBLICA,
                blankToNull(utmSource), blankToNull(utmMedium), blankToNull(utmCampaign),
                blankToNull(utmContent), blankToNull(utmTerm));
    }
}
