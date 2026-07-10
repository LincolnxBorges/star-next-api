package br.com.starprotecaoai.starprotecaoapi.vehicle.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.CreateVehicleData;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.repository.VehicleRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VehicleService {

    private final VehicleRepository vehicleRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;

    @Transactional
    public Vehicle create(UUID tenantId, UUID unitId, CreateVehicleData data) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));

        Vehicle vehicle = Vehicle.builder()
                .tenant(tenant)
                .unit(unit)
                .plate(data.plate().toUpperCase().replace("-", ""))
                .brand(data.brand())
                .model(data.model())
                .year(data.year())
                .fipeValue(data.fipeValue())
                .fipeCode(data.fipeCode())
                .fuel(data.fuel())
                .color(data.color())
                .category(data.category())
                .usageType(data.usageType())
                .build();

        return vehicleRepository.save(vehicle);
    }
}
