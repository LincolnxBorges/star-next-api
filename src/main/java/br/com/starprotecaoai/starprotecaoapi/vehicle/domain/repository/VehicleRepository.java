package br.com.starprotecaoai.starprotecaoapi.vehicle.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface VehicleRepository extends JpaRepository<Vehicle, UUID> {
}
