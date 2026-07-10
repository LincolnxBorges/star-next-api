package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;
import java.util.Collection;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UnitService {

    private final UnitRepository unitRepository;
    private final TenantRepository tenantRepository;

    @Transactional
    public UnitResponse create(UUID tenantId, CreateUnitRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));

        String slug = generateSlug(request.name());
        if (unitRepository.existsBySlugAndTenantId(slug, tenantId)) {
            slug = slug + "-" + UUID.randomUUID().toString().substring(0, 8);
        }

        Unit unit = Unit.builder()
                .tenant(tenant)
                .slug(slug)
                .name(request.name())
                .address(request.address())
                .city(request.city())
                .state(request.state())
                .active(true)
                .build();
        unit = unitRepository.save(unit);

        return toResponse(unit);
    }

    @Transactional(readOnly = true)
    public UnitResponse getById(UUID tenantId, UUID unitId) {
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
        return toResponse(unit);
    }

    @Transactional(readOnly = true)
    public UnitResponse getBySlug(UUID tenantId, String slug) {
        Unit unit = unitRepository.findBySlugAndTenantId(slug, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
        return toResponse(unit);
    }

    @Transactional(readOnly = true)
    public Page<UnitResponse> listByTenant(UUID tenantId, Pageable pageable) {
        return unitRepository.findAllByTenantIdAndActive(tenantId, true, pageable)
                .map(this::toResponse);
    }

    /**
     * Listagem escopada às unidades do usuário (claim {@code unit_ids} do JWT) — usada por roles
     * MANAGER/SELLER, que só enxergam as próprias unidades. Lista de unidades vazia → página vazia.
     */
    @Transactional(readOnly = true)
    public Page<UnitResponse> listByTenantScoped(UUID tenantId, Collection<UUID> unitIds, Pageable pageable) {
        if (unitIds == null || unitIds.isEmpty()) {
            return Page.empty(pageable);
        }
        return unitRepository.findAllByTenantIdAndActiveAndIdIn(tenantId, true, unitIds, pageable)
                .map(this::toResponse);
    }

    @Transactional
    public UnitResponse update(UUID tenantId, UUID unitId, UpdateUnitRequest request) {
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));

        if (request.name() != null) unit.setName(request.name());
        if (request.address() != null) unit.setAddress(request.address());
        if (request.city() != null) unit.setCity(request.city());
        if (request.state() != null) unit.setState(request.state());
        if (request.active() != null) unit.setActive(request.active());
        if (request.whatsappPhoneNumberId() != null)
            unit.setWhatsappPhoneNumberId(request.whatsappPhoneNumberId().isBlank() ? null : request.whatsappPhoneNumberId());
        if (request.whatsappEnabled() != null) unit.setWhatsappEnabled(request.whatsappEnabled());

        unit = unitRepository.save(unit);
        return toResponse(unit);
    }

    @Transactional
    public void deactivate(UUID tenantId, UUID unitId) {
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
        unit.setActive(false);
        unitRepository.save(unit);
    }

    private UnitResponse toResponse(Unit unit) {
        return new UnitResponse(
                unit.getId(), unit.getSlug(), unit.getName(), unit.getAddress(),
                unit.getCity(), unit.getState(), unit.isActive(),
                unit.getCreatedAt(),
                unit.getWhatsappPhoneNumberId(),
                unit.isWhatsappEnabled()
        );
    }

    private String generateSlug(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFD);
        return normalized
                .replaceAll("[\\p{InCombiningDiacriticalMarks}]", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("[\\s]+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
    }
}
