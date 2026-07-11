package br.com.starprotecaoai.starprotecaoapi.financial.application.dto;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Totais agregados dos lançamentos financeiros de uma unidade num período (janela de vencimento),
 * suficiente para alimentar os KPIs do painel. Espelha o padrão de {@code QuotationStats} do dashboard:
 * cabeçalhos calculados + breakdowns em mapa com todas as chaves preenchidas (zeros incluídos).
 * Valores {@code CANCELADO} são excluídos dos totais de cabeçalho.
 */
public record FinancialSummaryResponse(
        BigDecimal totalReceitas,   // RECEITA + PAGO
        BigDecimal totalDespesas,   // DESPESA + PAGO
        BigDecimal saldo,           // totalReceitas - totalDespesas
        BigDecimal aReceber,        // RECEITA + (PENDENTE + VENCIDO)
        BigDecimal vencido,         // RECEITA + VENCIDO
        Map<String, BigDecimal> byStatus,      // uma chave por FinancialEntryStatus (soma de amount)
        Map<String, BigDecimal> byDirection,   // uma chave por FinancialDirection (soma de amount, exceto CANCELADO)
        long count
) {}
