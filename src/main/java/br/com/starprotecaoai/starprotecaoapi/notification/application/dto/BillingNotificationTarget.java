package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Um lançamento a cobrar, com o contato do associado já resolvido.
 *
 * <p>Projeção JPQL, e não a entidade: o job precisa de nome, e-mail e telefone do associado, que estão
 * dois níveis abaixo ({@code FinancialEntry → Contract → Customer}). Carregar entidades traria N+1 na
 * melhor hipótese e {@code LazyInitializationException} no envio assíncrono. A projeção resolve os dois
 * numa query.
 */
public record BillingNotificationTarget(
        UUID entryId,
        UUID tenantId,
        UUID unitId,
        String contractNumber,
        String customerName,
        String customerEmail,
        String customerPhone,
        BigDecimal amount,
        OffsetDateTime dueDate
) {}
