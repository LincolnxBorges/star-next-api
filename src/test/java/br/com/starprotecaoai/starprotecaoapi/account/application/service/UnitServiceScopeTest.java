package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.PricingRuleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * Garante o escopo por unidade da listagem para roles MANAGER/SELLER: sem unit_ids não consulta o
 * banco (página vazia); com unit_ids consulta filtrando exatamente por esses ids.
 */
@ExtendWith(MockitoExtension.class)
class UnitServiceScopeTest {

    @Mock UnitRepository unitRepository;
    @Mock PricingRuleRepository pricingRuleRepository;

    @InjectMocks UnitService service;

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void scopedListWithNoUnitIdsReturnsEmptyWithoutQuery() {
        Page<?> result = service.listByTenantScoped(tenantId, List.of(), Pageable.unpaged());

        assertTrue(result.isEmpty());
        verify(unitRepository, never())
                .findAllByTenantIdAndActiveAndIdIn(any(), anyBoolean(), any(), any());
    }

    @Test
    void scopedListQueriesOnlyTheGivenUnitIds() {
        List<UUID> ids = List.of(UUID.randomUUID(), UUID.randomUUID());
        Pageable pageable = Pageable.unpaged();
        // Sinal "unidade sem regra de preço": uma query por tenant, não um exists por linha.
        when(pricingRuleRepository.findUnitIdsWithActiveRules(tenantId)).thenReturn(Set.of());
        when(unitRepository.findAllByTenantIdAndActiveAndIdIn(tenantId, true, ids, pageable))
                .thenReturn(Page.empty());

        service.listByTenantScoped(tenantId, ids, pageable);

        verify(unitRepository).findAllByTenantIdAndActiveAndIdIn(tenantId, true, ids, pageable);
    }

    @Test
    void managementListIncludesInactiveUnits() {
        Pageable pageable = Pageable.unpaged();
        // Sem isto, desativar uma unidade a tirava do painel e não havia como reativá-la.
        when(pricingRuleRepository.findUnitIdsWithActiveRules(tenantId)).thenReturn(Set.of());
        when(unitRepository.findAllByTenantId(tenantId, pageable)).thenReturn(Page.empty());

        service.listByTenantIncludingInactive(tenantId, pageable);

        verify(unitRepository).findAllByTenantId(tenantId, pageable);
        verify(unitRepository, never()).findAllByTenantIdAndActive(any(), anyBoolean(), any());
    }
}
