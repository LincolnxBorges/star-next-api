package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tool DRAFT "a Maria pagou, registra" — fecha o loop da inadimplência. Propõe marcar um lançamento como PAGO;
 * NÃO commita: devolve a ação que o humano confirma no dialog → PUT status=PAGO no endpoint já validado (que
 * seta {@code paidAt}). RBAC {OWNER,ADMIN,MANAGER} espelha o endpoint (SELLER não registra pagamento) — logo
 * o escopo nunca é de SELLER e carregar por {@code findByIdAndUnitId} (unit-scoped) é suficiente.
 */
@Component
@RequiredArgsConstructor
public class RegistrarPagamentoTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "registrar_pagamento",
            "Propõe marcar um lançamento financeiro (mensalidade/adesão) como PAGO — ação de escrita: devolve "
                    + "um rascunho que o usuário confirma na tela, não executa sozinha. Use quando disserem que "
                    + "alguém pagou (ex.: 'a Maria pagou a mensalidade', 'registra o pagamento X').",
            Set.of("OWNER", "ADMIN", "MANAGER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.DRAFT,
            4_000,
            Duration.ofSeconds(30));

    private final FinancialEntryRepository financialEntryRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return RegistrarPagamentoParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa contract → customer (LAZY)
    public Object execute(EffectiveScope scope, Object paramsObj) {
        RegistrarPagamentoParams params = (RegistrarPagamentoParams) paramsObj;

        UUID entryId;
        try {
            entryId = UUID.fromString(params.entryId());
        } catch (IllegalArgumentException | NullPointerException e) {
            return RegistrarPagamentoResult.refuse("Id de lançamento inválido.");
        }

        Optional<FinancialEntry> found = financialEntryRepository.findByIdAndUnitId(entryId, scope.unitId());
        if (found.isEmpty()) {
            return RegistrarPagamentoResult.refuse("Não encontrei esse lançamento no seu escopo.");
        }

        FinancialEntry entry = found.get();
        // Só PENDENTE ou VENCIDO podem virar PAGO (espelha validateStatusTransition do service).
        if (entry.getStatus() != FinancialEntryStatus.PENDENTE && entry.getStatus() != FinancialEntryStatus.VENCIDO) {
            return RegistrarPagamentoResult.refuse(
                    "Esse lançamento está " + entry.getStatus() + " e não pode ser marcado como pago.");
        }

        String contractNumber = entry.getContract() != null ? entry.getContract().getContractNumber() : null;
        String customerName = entry.getContract() != null && entry.getContract().getCustomer() != null
                ? entry.getContract().getCustomer().getName()
                : null;

        return RegistrarPagamentoResult.draft(new RegistrarPagamentoResult.Draft(
                "register_payment",
                entry.getId().toString(),
                entry.getAmount(),
                entry.getDueDate(),
                contractNumber,
                customerName,
                "PAGO",
                "ChangeFinancialEntryStatusDialog"));
    }
}
