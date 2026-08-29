package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import java.util.UUID;

/**
 * Tudo o que o envio de uma notificação precisa saber sobre o tenant e a unidade — <b>materializado</b>.
 *
 * <p>Existe por causa de {@code open-in-view=false}: o dispatcher roda em thread {@code @Async}, fora
 * de qualquer transação, e tocar um proxy LAZY de {@code Unit#getTenant()} ali estoura. O
 * {@code NotificationContextResolver} abre uma transação curta, lê tudo e devolve este record; daqui
 * para a frente ninguém mais toca em entidade JPA.
 *
 * @param postalAddress       endereço já formatado para o rodapé — da unidade quando ela tem um,
 *                            senão o do tenant. O associado recebe o e-mail da <b>filial</b> com que
 *                            ele fala, não da matriz.
 * @param tenantCnpj          só o tenant tem CNPJ; a unidade é filial operacional, não pessoa jurídica.
 * @param whatsappAccessToken credencial do tenant na Cloud API. Fica em memória só durante o dispatch
 *                            e nunca é logada nem persistida na notificação.
 */
public record NotificationContext(
        UUID tenantId,
        String tenantName,
        String logoUrl,
        String primaryColor,
        String emailFromAddress,
        String emailFromName,
        UUID unitId,
        String unitName,
        String unitPhone,
        String unitEmail,
        String postalAddress,
        String tenantCnpj,
        String whatsappPhoneNumberId,
        String whatsappAccessToken,
        boolean whatsappEnabled
) {}
