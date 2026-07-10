package br.com.starprotecaoai.starprotecaoapi.financial.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface FinancialEntryRepository extends JpaRepository<FinancialEntry, UUID>, JpaSpecificationExecutor<FinancialEntry> {

    Optional<FinancialEntry> findByIdAndUnitId(UUID id, UUID unitId);

    // Carrega o contract junto na query da página (ToOne) — evita o N+1 de e.getContract() no toResponse da listagem.
    @Override
    @EntityGraph(attributePaths = "contract")
    Page<FinancialEntry> findAll(Specification<FinancialEntry> spec, Pageable pageable);
}
