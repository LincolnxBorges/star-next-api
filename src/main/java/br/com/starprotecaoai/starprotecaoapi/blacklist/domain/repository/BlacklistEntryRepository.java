package br.com.starprotecaoai.starprotecaoapi.blacklist.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.blacklist.domain.entity.BlacklistEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface BlacklistEntryRepository extends JpaRepository<BlacklistEntry, UUID> {

    List<BlacklistEntry> findAllByUnitIdAndActiveTrue(UUID unitId);

    Optional<BlacklistEntry> findByIdAndUnitId(UUID id, UUID unitId);

    @Query("""
            SELECT b FROM BlacklistEntry b
            WHERE b.unit.id = :unitId AND b.active = true
            AND upper(b.brand) = upper(:brand)
            AND (b.model IS NULL OR upper(b.model) = upper(:model))
            """)
    List<BlacklistEntry> findMatchingEntries(UUID unitId, String brand, String model);
}
