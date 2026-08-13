package br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums;

/**
 * Por onde a cotação (ou o lead) entrou.
 *
 * <h2>Isto é observabilidade, não analytics de marketing</h2>
 * Com 50 landings no ar, uma que <b>para</b> de converter é invisível sem origem gravada: um funil que
 * zera é o alerta de que o certificado de alguém expirou, de que o DNS caiu ou de que a unidade ficou
 * sem regra de preço. Sem este campo, lead de landing, cotação vinda do WhatsApp Flows e cotação
 * digitada pelo vendedor são indistinguíveis na tabela.
 *
 * <p>{@link #MANUAL} é o default do schema porque é o que descreve as linhas que já existiam quando a
 * coluna entrou — cotação criada por um humano no painel.
 */
public enum QuotationSource {
    /** Formulário público da landing, em domínio próprio do cliente. */
    LANDING_PUBLICA,
    /** Cotação self-service iniciada por WhatsApp Flows. */
    WHATSAPP_FLOW,
    /** Digitada no painel por um vendedor/gestor. */
    MANUAL
}
