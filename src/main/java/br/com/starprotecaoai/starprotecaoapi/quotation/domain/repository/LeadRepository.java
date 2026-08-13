package br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Lead;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.UUID;

/**
 * {@code JpaSpecificationExecutor} porque toda leitura do painel passa por {@code DataScopeSpecs}
 * ({@code inUnit} + {@code ownedBySeller} para a role SELLER) — nenhum finder derivado seria capaz de
 * compor esse escopo sem duplicar a regra no service.
 *
 * <p>Sem finder por id cru: recurso de tenant nunca é carregado por {@code findById}. O carregamento
 * escopado vive em {@code LeadService.findLeadScopedOrThrow}.
 */
public interface LeadRepository extends JpaRepository<Lead, UUID>, JpaSpecificationExecutor<Lead> {
}
