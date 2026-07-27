package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;

/**
 * Tool de LEITURA "quem está devendo?". Lista lançamentos VENCIDOS no escopo — carregados por Specification
 * escopada ({@code inUnit + withStatus(VENCIDO)} e, para SELLER, {@code + ownedBySellerViaContract}), nunca
 * {@code findAll} sem escopo. Limita o retorno (topo por vencimento mais antigo) para controlar tokens.
 */
@Component
@RequiredArgsConstructor
public class InadimplentesTool implements AiTool {

    private static final int MAX_ITEMS = 20;

    private static final AiToolSpec SPEC = new AiToolSpec(
            "inadimplentes",
            "Lista de mensalidades/lançamentos VENCIDOS (inadimplência) no escopo, do mais antigo ao mais "
                    + "recente, com associado, contrato, valor e dias em atraso. Use para 'quem está devendo?', "
                    + "'quais mensalidades venceram?'. Considera apenas lançamentos JÁ marcados como vencidos.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            8_000,
            Duration.ofSeconds(30));

    private final FinancialEntryRepository financialEntryRepository;

    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return InadimplentesParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa contract → customer (LAZY) para o nome do associado
    public Object execute(EffectiveScope scope, Object paramsObj) {
        Specification<FinancialEntry> spec = DataScopeSpecs.<FinancialEntry>inUnit(scope.unitId())
                .and(DataScopeSpecs.withStatus(FinancialEntryStatus.VENCIDO));
        if (scope.isSellerScoped()) {
            spec = spec.and(DataScopeSpecs.ownedBySellerViaContract(scope.sellerId()));
        }

        Page<FinancialEntry> page = financialEntryRepository.findAll(spec,
                PageRequest.of(0, MAX_ITEMS, Sort.by(Sort.Direction.ASC, "dueDate")));

        LocalDate today = LocalDate.now(ZoneId.of(businessZone));
        List<InadimplentesResult.Item> items = page.getContent().stream()
                .map(entry -> toItem(entry, today))
                .toList();

        return new InadimplentesResult(page.getTotalElements(), items);
    }

    private InadimplentesResult.Item toItem(FinancialEntry entry, LocalDate today) {
        String contractNumber = entry.getContract() != null ? entry.getContract().getContractNumber() : null;
        String customerName = entry.getContract() != null && entry.getContract().getCustomer() != null
                ? entry.getContract().getCustomer().getName()
                : null;
        // Dias de calendário no fuso de negócio (não blocos de 24h), consistente com o resto do módulo.
        LocalDate dueDay = entry.getDueDate().atZoneSameInstant(ZoneId.of(businessZone)).toLocalDate();
        long diasEmAtraso = Math.max(0, ChronoUnit.DAYS.between(dueDay, today));
        return new InadimplentesResult.Item(
                entry.getId().toString(),
                entry.getAmount(),
                entry.getDueDate(),
                diasEmAtraso,
                contractNumber,
                customerName);
    }
}
