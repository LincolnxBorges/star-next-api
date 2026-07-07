# Repository Pattern (Star Next backend)

Padrões reais. Escolha os finders pelo que o service consome; escope sempre por unidade/tenant.

## 1. Completo com specs + counts (padrão para recurso com listagem filtrada)

`quotation/domain/repository/QuotationRepository.java`:

```java
public interface <Entity>Repository
        extends JpaRepository<<Entity>, UUID>, JpaSpecificationExecutor<<Entity>> {

    Optional<<Entity>> findByIdAndUnitId(UUID id, UUID unitId);   // item único ESCOPADO

    Page<<Entity>> findAllByUnitId(UUID unitId, Pageable pageable);
    Page<<Entity>> findAllByUnitIdAndStatus(UUID unitId, <Status> status, Pageable pageable);

    long countByUnitIdAndStatus(UUID unitId, <Status> status);
    long countByTenantIdAndStatus(UUID tenantId, <Status> status);
}
```

`JpaSpecificationExecutor` habilita, no service:

```java
repository.findAll(DataScopeSpecs.inUnit(unitId).and(DataScopeSpecs.withStatus(status)), pageable);
repository.findOne(DataScopeSpecs.<<Entity>>inUnit(unitId).and(DataScopeSpecs.hasId(id)));
```

## 2. Mínimo enxuto (recurso simples)

`financial/domain/repository/FinancialEntryRepository.java` — só o essencial, mas com specs (o service
lista com `DataScopeSpecs`):

```java
public interface FinancialEntryRepository
        extends JpaRepository<FinancialEntry, UUID>, JpaSpecificationExecutor<FinancialEntry> {

    Optional<FinancialEntry> findByIdAndUnitId(UUID id, UUID unitId);
}
```

## 3. Com @Query JPQL (busca textual, case-insensitive, sequência)

`customer/domain/repository/CustomerRepository.java` — note: **não** estende `JpaSpecificationExecutor`
(usa `@Query` em vez de specs):

```java
@Query("SELECT c FROM Customer c WHERE c.unit.id = :unitId AND lower(c.email) = lower(:email)")
Optional<Customer> findByEmailAndUnitId(String email, UUID unitId);

@Query("""
        SELECT c FROM Customer c
        WHERE c.unit.id = :unitId
        AND (lower(c.name) LIKE lower(concat('%', :search, '%'))
             OR lower(c.email) LIKE lower(concat('%', :search, '%'))
             OR c.phone LIKE concat('%', :search, '%')
             OR c.cpf LIKE concat('%', :search, '%'))
        """)
Page<Customer> searchByUnitId(UUID unitId, String search, Pageable pageable);
```

`contract/domain/repository/ContractRepository.java` — geração de sequência (nº `YYYY-NNNN`) e `existsBy`:

```java
boolean existsByQuotationId(UUID quotationId);

@Query("SELECT COALESCE(MAX(CAST(SUBSTRING(c.contractNumber, 6) AS integer)), 0) " +
       "FROM Contract c WHERE c.tenant.id = :tenantId AND c.contractNumber LIKE :yearPrefix")
int findMaxSequenceForTenantAndYear(@Param("tenantId") UUID tenantId, @Param("yearPrefix") String yearPrefix);
```

## Escolha rápida

| Necessidade | Como |
|---|---|
| buscar 1 item de forma segura | `findByIdAndUnitId(id, unitId)` → `Optional` |
| listar por unidade (+ filtros fixos) | derived `findAllByUnitId...` **ou** specs (`DataScopeSpecs`) |
| listagem com filtros dinâmicos/opcionais | `JpaSpecificationExecutor` + `DataScopeSpecs` no service |
| busca textual multi-campo | `@Query` JPQL com `LIKE lower(concat('%', :s, '%'))` |
| comparação case-insensitive | `@Query` com `lower(x) = lower(:v)` |
| contadores de dashboard | `countByUnitIdAndStatus` / `countByTenantIdAndStatus` |
| existência | `existsBy<Campo>` |
| próximo nº sequencial (YYYY-NNNN) | `@Query` com `MAX(CAST(SUBSTRING(...)))` + `@Param` |

## Teste (só p/ @Query não trivial)

```java
@DataJpaTest
@Import(TestcontainersConfiguration.class)   // Postgres efêmero, já usado no projeto
class <Entity>RepositoryTest {

    @Autowired <Entity>Repository repository;

    @Test
    void searchMatchesByNameCaseInsensitive() {
        // given: persistir entidades
        // when: repository.searchByUnitId(unitId, "ful", PageRequest.of(0,10))
        // then: assertThat(page.getContent()).extracting(...).contains(...)
    }
}
```

Derived queries simples (`findByIdAndUnitId`, `countBy...`) **não** precisam de teste — é o Spring Data
que as implementa.
