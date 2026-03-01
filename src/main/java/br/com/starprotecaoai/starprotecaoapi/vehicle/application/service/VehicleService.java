package br.com.starprotecaoai.starprotecaoapi.vehicle.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.repository.VehicleRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class VehicleService {

    private final VehicleRepository vehicleRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;

    @Transactional
    public Vehicle create(UUID tenantId, UUID unitId, String plate, String brand, String model,
                          String year, BigDecimal fipeValue, String fipeCode, String fuel,
                          String color, VehicleCategory category, UsageType usageType) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));

        Vehicle vehicle = Vehicle.builder()
                .tenant(tenant)
                .unit(unit)
                .plate(plate.toUpperCase().replace("-", ""))
                .brand(brand)
                .model(model)
                .year(year)
                .fipeValue(fipeValue)
                .fipeCode(fipeCode)
                .fuel(fuel)
                .color(color)
                .category(category)
                .usageType(usageType)
                .build();

        return vehicleRepository.save(vehicle);
    }
}
