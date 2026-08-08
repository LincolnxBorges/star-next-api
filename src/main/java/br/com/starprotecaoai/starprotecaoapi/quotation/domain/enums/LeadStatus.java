package br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums;

/**
 * Status de atendimento de um {@code Lead} — contato capturado na landing quando o veículo não pôde
 * ser cotado. Sem isto, a lista de leads só cresce e o vendedor não tem como marcar o que já
 * trabalhou.
 *
 * <pre>
 * NOVO ──► EM_CONTATO ──► CONVERTIDO   (terminal)
 *   │           │
 *   └───────────┴────────► DESCARTADO  (terminal, exige motivo)
 *
 * NOVO ──────────────────► CONVERTIDO  (atalho permitido)
 * </pre>
 *
 * <p><b>{@code NOVO → CONVERTIDO} direto é permitido</b> — vendedor que fecha no primeiro contato não
 * deveria pagar um clique intermediário. O custo é perder a taxa de contato derivada do status, que é
 * recuperável pelo histórico de auditoria se um dia importar.
 *
 * <p><b>{@code CONVERTIDO} é marcador manual</b>: não cria {@code Quotation} nem vincula a uma. Ligar
 * {@code Lead → Quotation} daria conversão medida de verdade, mas é feature própria — fica para depois
 * de o funil estar no ar.
 */
public enum LeadStatus {
    NOVO, EM_CONTATO, CONVERTIDO, DESCARTADO
}
