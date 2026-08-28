package br.com.starprotecaoai.starprotecaoapi.notification.domain.enums;

/**
 * Canal por onde a notificação sai.
 *
 * <p>O enum já existiu e foi removido em {@code 1766363} por ser código morto — ninguém o consultava.
 * Volta com razão de ser: agora é <b>coluna persistida</b> ({@code notifications.channel}) e o que o
 * {@code NotificationDispatcher} usa para rotear o envio.
 *
 * <p>Cada canal é uma linha independente na tabela: um mesmo fato de domínio gera até duas
 * notificações, e o fracasso de uma nunca suprime a outra. E-mail é o canal garantido; WhatsApp é
 * condicionado à configuração do tenant (credencial Cloud API + template HSM aprovado).
 */
public enum NotificationChannel {
    EMAIL,
    WHATSAPP
}
