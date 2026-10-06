package br.com.starprotecaoai.starprotecaoapi.financial.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;

/**
 * Gera os lançamentos financeiros de abertura quando um contrato nasce (adesão + 1ª mensalidade).
 *
 * <p>Síncrono e <b>na mesma transação</b> da conversão da cotação (padrão do {@code AuditLogListener},
 * {@code @EventListener} — <b>não</b> {@code @Async}/{@code @TransactionalEventListener}): estes lançamentos
 * são dado de domínio, não notificação — se a geração falhar, a criação do contrato deve sofrer rollback
 * junto, evitando um contrato sem cobrança financeira.
 *
 * <p>Os valores vêm da cotação vinculada ({@code Contract} não tem campos monetários). MVP: só a 1ª
 * mensalidade; a recorrência mensal fica para um job de faturamento futuro. Comissão não é gerada
 * (sem regra de comissão definida). As datas de vencimento são premissa de negócio — ponto de extensão
 * futuro por tenant, como a taxa de participação e o desconto da adesão já são
 * ({@code TenantPricingSettings}). A participação não gera receita aqui: o associado a paga no sinistro.
 */
@Component
@RequiredArgsConstructor
public class ContractFinancialListener {

    private final ContractRepository contractRepository;
    private final FinancialEntryRepository financialEntryRepository;

    @EventListener
    public void onContractCreated(ContractCreatedEvent event) {
        Contract contract = contractRepository.findByIdAndUnitId(event.contractId(), event.unitId())
                .orElseThrow(() -> new EntityNotFoundException("Contrato não encontrado para geração financeira"));
        Quotation quotation = contract.getQuotation();
        OffsetDateTime startedAt = contract.getStartedAt();

        // Adesão: cobrada na abertura (valor com desconto efetivamente praticado). Cotação sem adesão
        // não lança nada — não há o que receber. Desconto 100% lança R$ 0,00: a adesão existe.
        if (quotation.getAdhesionFeeDiscounted() != null) {
            financialEntryRepository.save(baseEntry(contract)
                    .type(FinancialEntryType.ADESAO)
                    .amount(quotation.getAdhesionFeeDiscounted())
                    .dueDate(startedAt)
                    .description("Adesão do contrato " + contract.getContractNumber())
                    .build());
        }

        // 1ª mensalidade: vence um mês após o início do contrato.
        financialEntryRepository.save(baseEntry(contract)
                .type(FinancialEntryType.MENSALIDADE)
                .amount(quotation.getMonthlyFee())
                .dueDate(startedAt.plusMonths(1))
                .description("Mensalidade do contrato " + contract.getContractNumber())
                .build());
    }

    private FinancialEntry.FinancialEntryBuilder baseEntry(Contract contract) {
        return FinancialEntry.builder()
                .tenant(contract.getTenant())
                .unit(contract.getUnit())
                .contract(contract)
                .direction(FinancialDirection.RECEITA)
                .status(FinancialEntryStatus.PENDENTE);
    }
}
