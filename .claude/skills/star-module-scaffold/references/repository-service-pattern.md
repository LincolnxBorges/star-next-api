# Repository + Service + DTO Pattern (Star Next backend)

As camadas que a orquestração gera **inline** (ainda sem skill dedicada). Padrão real de `quotation/`.

## Repository

`quotation/domain/repository/QuotationRepository.java`:

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.entity.<Entity>;
import br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.enums.<Entity>Status;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface <Entity>Repository
        extends JpaRepository<<Entity>, UUID>, JpaSpecificationExecutor<<Entity>> {

    // finder escopado obrigatório (nunca findById cru para recurso multi-tenant)
    Optional<<Entity>> findByIdAndUnitId(UUID id, UUID unitId);

    Page<<Entity>> findAllByUnitId(UUID unitId, Pageable pageable);

    // counts para dashboard, se necessário
    long countByUnitIdAndStatus(UUID unitId, <Entity>Status status);
}
```

- Sempre `JpaRepository<Entity, UUID>` + `JpaSpecificationExecutor<Entity>` (habilita `DataScopeSpecs`).
- Listagens complexas → `findAll(Specification, Pageable)`; buscas simples → derived queries escopadas.

## DataScopeSpecs (shared — reutilizar, não recriar)

`shared/security/DataScopeSpecs.java` já oferece specs compostas por unidade/dono/status:

```java
Specification<<Entity>> spec = DataScopeSpecs.inUnit(unitId);
if ("SELLER".equals(userDetails.getRole())) {
    spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerId(userDetails)));
}
if (status != null) spec = spec.and(DataScopeSpecs.withStatus(status));
// busca por id escopada:
DataScopeSpecs.<<Entity>>inUnit(unitId).and(DataScopeSpecs.hasId(id));
```

Disponíveis: `inUnit`, `ownedBySeller`, `ownedBySellerViaContract`, `hasId`, `withStatus`,
`withCustomerId`, `withContractId`, `withType`.

## DTOs (records + Bean Validation)

```java
public record Create<Entity>Request(
    @NotBlank String nome,
    @NotNull BigDecimal valor,
    UUID opcionalId
) {}

public record Update<Entity>StatusRequest(
    @NotNull <Entity>Status status,
    String rejectionReason      // condicional, validado no service
) {}

public record <Entity>Response(
    UUID id,
    <Entity>Status status,
    /* ... campos expostos ... */
    OffsetDateTime createdAt
) {}
```

Validadores custom já existentes: `@CPF`, `@Phone`, `@Placa`, `@CEP`, `@UF` (`shared/validation/`).

## Service (CRUD escopado)

`quotation/application/service/QuotationService.java`:

```java
@Service
@RequiredArgsConstructor
public class <Entity>Service {

    private final <Entity>Repository repository;
    private final ApplicationEventPublisher eventPublisher;   // se houver transição de status

    @Transactional
    public <Entity>Response create(UUID tenantId, UUID unitId, UUID authorId, Create<Entity>Request req) {
        // resolver relacionamentos (findTenantOrThrow/findUnitOrThrow), montar via builder, save
        var entity = repository.save(<Entity>.builder()/* ... */.build());
        return toResponse(entity);
    }

    @Transactional(readOnly = true)
    public Page<<Entity>Response> list(UUID unitId, <Entity>Status status, CustomUserDetails user, Pageable pageable) {
        Specification<<Entity>> spec = DataScopeSpecs.inUnit(unitId);
        if ("SELLER".equals(user.getRole())) spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerId(user)));
        if (status != null) spec = spec.and(DataScopeSpecs.withStatus(status));
        return repository.findAll(spec, pageable).map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public <Entity>Response getById(UUID unitId, UUID id, CustomUserDetails user) {
        var spec = DataScopeSpecs.<<Entity>>inUnit(unitId).and(DataScopeSpecs.hasId(id));
        if ("SELLER".equals(user.getRole())) spec = spec.and(DataScopeSpecs.ownedBySeller(resolveSellerId(user)));
        return repository.findOne(spec)
                .map(this::toResponse)
                .orElseThrow(() -> new EntityNotFoundException("<Entity> not found"));
    }

    // updateStatus(...) é gerado pela skill star-status-transition-service

    private <Entity>Response toResponse(<Entity> e) { /* mapear entidade → DTO */ }
}
```

Convenções: `@Transactional` (escrita) / `@Transactional(readOnly = true)` (leitura); helpers privados
`find...OrThrow` lançando `EntityNotFoundException` (→404); regra de negócio → `IllegalArgumentException` (→400);
nunca expor a entidade JPA — sempre `toResponse`.

## Teste do service

`@ExtendWith(MockitoExtension.class)`, repository mockado; cobrir create (save + response), list
(spec aplicada + escopo SELLER), getById (encontrado / `EntityNotFoundException`). A transição de status
tem seus próprios testes gerados pela `star-status-transition-service`.
