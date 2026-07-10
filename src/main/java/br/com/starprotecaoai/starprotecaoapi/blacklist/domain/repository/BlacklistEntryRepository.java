package br.com.starprotecaoai.starprotecaoapi.blacklist.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.entity.BlacklistEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface BlacklistEntryRepository extends JpaRepository<BlacklistEntry, UUID> {

    Page<BlacklistEntry> findAllByUnitIdAndActiveTrue(UUID unitId, Pageable pageable);

    Optional<BlacklistEntry> findByIdAndUnitId(UUID id, UUID unitId);

    // Teste de existência no caminho quente do lookup de placa — evita hidratar entidades só p/ isEmpty().
    @Query("""
            SELECT COUNT(b) > 0 FROM BlacklistEntry b
            WHERE b.unit.id = :unitId AND b.active = true
            AND upper(b.brand) = upper(:brand)
            AND (b.model IS NULL OR upper(b.model) = upper(:model))
            """)
    boolean existsMatchingEntry(UUID unitId, String brand, String model);
}
