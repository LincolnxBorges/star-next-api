package br.com.starprotecaoai.starprotecaoapi.blacklist.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.BlacklistEntryResponse;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.CreateBlacklistEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.entity.BlacklistEntry;
import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.repository.BlacklistEntryRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class BlacklistService {

    private final BlacklistEntryRepository blacklistEntryRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;

    @Transactional(readOnly = true)
    public List<BlacklistEntryResponse> listActive(UUID unitId) {
        return blacklistEntryRepository.findAllByUnitIdAndActiveTrue(unitId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public BlacklistEntryResponse create(UUID tenantId, UUID unitId, CreateBlacklistEntryRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));

        BlacklistEntry entry = BlacklistEntry.builder()
                .tenant(tenant)
                .unit(unit)
                .brand(request.brand().trim())
                .model(request.model() != null ? request.model().trim() : null)
                .reason(request.reason() != null ? request.reason().trim() : "Nao trabalhamos com este veiculo")
                .build();
        entry = blacklistEntryRepository.save(entry);

        return toResponse(entry);
    }

    @Transactional
    public void delete(UUID unitId, UUID entryId) {
        BlacklistEntry entry = blacklistEntryRepository.findByIdAndUnitId(entryId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Blacklist entry not found"));
        entry.setActive(false);
        blacklistEntryRepository.save(entry);
    }

    public boolean isBlacklisted(UUID unitId, String brand, String model) {
        return !blacklistEntryRepository.findMatchingEntries(unitId, brand, model).isEmpty();
    }

    private BlacklistEntryResponse toResponse(BlacklistEntry entry) {
        return new BlacklistEntryResponse(
                entry.getId(),
                entry.getBrand(),
                entry.getModel(),
                entry.getReason(),
                entry.isActive(),
                entry.getCreatedAt()
        );
    }
}
