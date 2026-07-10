package br.com.starprotecaoai.starprotecaoapi.blacklist.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.CreateBlacklistEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.entity.BlacklistEntry;
import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.repository.BlacklistEntryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Normalização blank→null no create: model em branco vira bloqueio brand-wide (não uma entrada inócua
 * com ""), e reason em branco cai no default.
 */
@ExtendWith(MockitoExtension.class)
class BlacklistServiceTest {

    @Mock BlacklistEntryRepository blacklistEntryRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;

    @InjectMocks BlacklistService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @Test
    void blankModelAndReasonAreNormalized() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(mock(Tenant.class)));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(mock(Unit.class)));
        when(blacklistEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.create(tenantId, unitId, new CreateBlacklistEntryRequest("FIAT", "   ", "   "));

        ArgumentCaptor<BlacklistEntry> captor = ArgumentCaptor.forClass(BlacklistEntry.class);
        verify(blacklistEntryRepository).save(captor.capture());
        BlacklistEntry saved = captor.getValue();

        assertThat(saved.getModel()).isNull(); // bloqueio brand-wide, não ""
        assertThat(saved.getReason()).isEqualTo("Nao trabalhamos com este veiculo");
    }
}
