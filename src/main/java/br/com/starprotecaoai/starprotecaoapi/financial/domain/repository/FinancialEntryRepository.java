package br.com.starprotecaoai.starprotecaoapi.financial.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialEntryRepository extends JpaRepository<FinancialEntry, UUID>, JpaSpecificationExecutor<FinancialEntry> {

    Optional<FinancialEntry> findByIdAndUnitId(UUID id, UUID unitId);

    // Carrega o contract junto na query da página (ToOne) — evita o N+1 de e.getContract() no toResponse da listagem.
    @Override
    @EntityGraph(attributePaths = "contract")
    Page<FinancialEntry> findAll(Specification<FinancialEntry> spec, Pageable pageable);

    /*
     * As quatro agregações abaixo devolvem FinancialAggregateRow — projeção tipada, não Object[].
     * Quem transforma linha em total é o FinancialPositionService; aqui só se decide o RECORTE
     * (unidade/associado × vendedor). Janela de vencimento meio-aberta [start, end), como nas
     * agregações de período do dashboard.
     */

    // Agregação para o summary/KPIs do painel.
    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow(
                fe.status, fe.direction, sum(fe.amount), count(fe))
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.dueDate >= :start and fe.dueDate < :end
            group by fe.status, fe.direction
            """)
    List<FinancialAggregateRow> aggregateByUnit(@Param("unitId") UUID unitId,
                                                @Param("start") OffsetDateTime start,
                                                @Param("end") OffsetDateTime end);

    // Escopo SELLER: FinancialEntry não tem seller direto — restringe via contract.seller (igual ao ownedBySellerViaContract).
    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow(
                fe.status, fe.direction, sum(fe.amount), count(fe))
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.contract.seller.id = :sellerId
              and fe.dueDate >= :start and fe.dueDate < :end
            group by fe.status, fe.direction
            """)
    List<FinancialAggregateRow> aggregateByUnitAndSeller(@Param("unitId") UUID unitId,
                                                         @Param("sellerId") UUID sellerId,
                                                         @Param("start") OffsetDateTime start,
                                                         @Param("end") OffsetDateTime end);

    // Posição financeira de UM associado (cliente_360), sem janela de período (é um retrato acumulado).
    // Escopo via contract.customer/contract.seller (FinancialEntry não tem customer/seller direto),
    // como o ownedBySellerViaContract.
    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow(
                fe.status, fe.direction, sum(fe.amount), count(fe))
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.contract.customer.id = :customerId
            group by fe.status, fe.direction
            """)
    List<FinancialAggregateRow> aggregateByCustomer(@Param("unitId") UUID unitId,
                                                    @Param("customerId") UUID customerId);

    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow(
                fe.status, fe.direction, sum(fe.amount), count(fe))
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.contract.customer.id = :customerId
              and fe.contract.seller.id = :sellerId
            group by fe.status, fe.direction
            """)
    List<FinancialAggregateRow> aggregateByCustomerAndSeller(@Param("unitId") UUID unitId,
                                                             @Param("customerId") UUID customerId,
                                                             @Param("sellerId") UUID sellerId);

    /**
     * Alvos de cobrança para o job de notificação: mensalidades a receber numa janela de vencimento.
     *
     * <p>Projeção, e não entidade: o contato do associado está dois níveis abaixo
     * ({@code FinancialEntry → Contract → Customer}) e o envio é assíncrono, fora de transação —
     * carregar entidades daria N+1 na melhor hipótese e {@code LazyInitializationException} na pior.
     *
     * <p>⚠️ {@code fe.contract is not null} é <b>obrigatório</b>: {@code contract_id} é nulável
     * (V37:5 — o {@code FinancialEntryController} cria lançamentos avulsos, sem contrato). Sem esse
     * filtro, o join em {@code fe.contract.customer} descarta silenciosamente esses lançamentos numa
     * query e estoura em outra; deixá-lo explícito é o que torna a intenção verificável.
     *
     * <p>Janela meio-aberta {@code [start, end)}, como as agregações de período do dashboard.
     */
    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget(
                fe.id, fe.tenant.id, fe.unit.id, fe.contract.contractNumber,
                fe.contract.customer.id,
                fe.contract.customer.name, fe.contract.customer.email, fe.contract.customer.phone,
                fe.amount, fe.dueDate)
            from FinancialEntry fe
            where fe.status = :status
              and fe.type = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType.MENSALIDADE
              and fe.direction = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection.RECEITA
              and fe.contract is not null
              and fe.dueDate >= :start and fe.dueDate < :end
            """)
    List<BillingNotificationTarget> findBillingTargets(@Param("status") FinancialEntryStatus status,
                                                       @Param("start") OffsetDateTime start,
                                                       @Param("end") OffsetDateTime end);

    // Job diário: marca em lote os PENDENTE já vencidos. Não passa por evento/auditoria por lançamento (estado mecânico).
    // Bulk JPQL não dispara @UpdateTimestamp nem o optimistic locking (@Version), então updatedAt e version são bumpados à mão.
    @Modifying(clearAutomatically = true)
    @Query("""
            update FinancialEntry fe
               set fe.status = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus.VENCIDO,
                   fe.updatedAt = :now,
                   fe.version = fe.version + 1
             where fe.status = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus.PENDENTE
               and fe.dueDate < :now
            """)
    int markOverdue(@Param("now") OffsetDateTime now);
}
