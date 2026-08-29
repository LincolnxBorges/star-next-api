package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import java.util.UUID;

/**
 * O que o módulo de notificação precisa saber sobre um associado antes de enfileirar qualquer coisa.
 *
 * <p>Projeção, e não a entidade {@code Customer}: quem consulta isto é o {@code NotificationService},
 * chamado de dentro de um listener {@code @Async} — fora de transação, com {@code open-in-view=false},
 * onde tocar {@code customer.getUnit()} estoura. Trazer quatro colunas escalares numa query resolve o
 * problema e ainda evita carregar endereços que ninguém vai ler.
 *
 * @param unsubscribeToken segredo do link de descadastro, repassado nas variáveis do template para o
 *                         rodapé montar a URL. Só acompanha notificação de e-mail.
 */
public record CustomerNotificationPreferences(
        UUID customerId,
        boolean notifyEmail,
        boolean notifyWhatsapp,
        UUID unsubscribeToken
) {}
