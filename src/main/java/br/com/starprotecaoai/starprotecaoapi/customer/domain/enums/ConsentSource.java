package br.com.starprotecaoai.starprotecaoapi.customer.domain.enums;

/**
 * Por onde o associado consentiu em receber WhatsApp.
 *
 * <p>Existe porque um booleano não prova consentimento. A Meta exige opt-in para disparar template
 * HSM e a LGPD exige que o controlador consiga <b>demonstrar</b> o consentimento — as duas perguntam
 * "quando e por onde", e é isto que {@code whatsapp_opt_in_source} + {@code whatsapp_opt_in_at}
 * respondem quando a operadora for questionada.
 */
public enum ConsentSource {

    /** Marcado pelo próprio associado no formulário da landing de cotação pública. */
    FUNIL_PUBLICO,

    /** Registrado por um usuário da operadora no painel — consentimento colhido fora do sistema. */
    ADMIN
}
