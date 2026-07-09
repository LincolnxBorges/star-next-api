package br.com.starprotecaoai.starprotecaoapi.financial.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface FinancialEntryRepository extends JpaRepository<FinancialEntry, UUID>, JpaSpecificationExecutor<FinancialEntry> {

    Optional<FinancialEntry> findByIdAndUnitId(UUID id, UUID unitId);
}
