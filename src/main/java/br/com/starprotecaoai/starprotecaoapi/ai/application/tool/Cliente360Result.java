package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Resultado de {@code cliente_360}. Três desfechos: {@code ok} (associado resolvido, com histórico consolidado),
 * {@code needs_disambiguation} (o termo casou vários — devolve candidatos, a tool NÃO escolhe) ou {@code not_found}.
 * Nomes/números vêm do JSON (render determinístico); o modelo só narra por cima.
 *
 * @param status     {@code "ok"} | {@code "needs_disambiguation"} | {@code "not_found"}
 * @param message    explicação (quando not_found); null caso contrário
 * @param candidates candidatos para desambiguar (quando needs_disambiguation); null caso contrário
 * @param cliente    histórico consolidado (quando ok); null caso contrário
 */
public record Cliente360Result(String status, String message, List<Candidate> candidates, Customer360 cliente) {

    public static Cliente360Result ok(Customer360 cliente) {
        return new Cliente360Result("ok", null, null, cliente);
    }

    public static Cliente360Result disambiguation(List<Candidate> candidates) {
        return new Cliente360Result("needs_disambiguation", null, candidates, null);
    }

    public static Cliente360Result notFound(String message) {
        return new Cliente360Result("not_found", message, null, null);
    }

    /** @param customerId id para o navegar/consultas seguintes */
    public record Candidate(String customerId, String name, String cpf, String phone) {
    }

    /**
     * @param customerId     id do associado
     * @param name           nome
     * @param email          e-mail
     * @param phone          telefone
     * @param cpf            CPF
     * @param quotations     cotações do associado no escopo (mais recentes primeiro)
     * @param contracts      contratos do associado no escopo
     * @param sinistros      sinistros do associado no escopo
     * @param financeiro     posição financeira acumulada (recebido/a receber/vencido) dos contratos dele
     * @param ultimaInteracao data do registro mais recente do associado (cotação/contrato/sinistro/cadastro)
     */
    public record Customer360(
            String customerId,
            String name,
            String email,
            String phone,
            String cpf,
            List<QuotationRef> quotations,
            List<ContractRef> contracts,
            List<SinistroRef> sinistros,
            FinancialPosition financeiro,
            OffsetDateTime ultimaInteracao
    ) {
    }

    public record QuotationRef(String quotationId, String status, OffsetDateTime createdAt) {
    }

    public record ContractRef(String contractId, String contractNumber, String status) {
    }

    /** @param contractNumber nº do contrato ao qual o sinistro pertence ("esse contrato tem sinistro?") */
    public record SinistroRef(String sinistroId, String claimNumber, String status, String contractNumber) {
    }

    /**
     * @param recebido  receitas já PAGAS do associado
     * @param aReceber  receitas PENDENTE + VENCIDO (ainda não recebidas)
     * @param vencido   receitas VENCIDAS (inadimplência do associado)
     */
    public record FinancialPosition(BigDecimal recebido, BigDecimal aReceber, BigDecimal vencido) {
    }
}
