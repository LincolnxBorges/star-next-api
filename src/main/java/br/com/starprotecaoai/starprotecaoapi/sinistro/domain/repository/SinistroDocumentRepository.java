package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.SinistroDocument;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SinistroDocumentRepository extends JpaRepository<SinistroDocument, UUID> {

    List<SinistroDocument> findAllBySinistroId(UUID sinistroId);

    // Busca em lote os documentos de vários sinistros — evita o N+1 (1 query por linha) na listagem.
    List<SinistroDocument> findAllBySinistroIdIn(Collection<UUID> sinistroIds);

    Optional<SinistroDocument> findByIdAndSinistroId(UUID id, UUID sinistroId);
}
