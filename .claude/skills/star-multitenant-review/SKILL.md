---
name: star-multitenant-review
description: Revisa o diff atual (working tree ou vs. uma base/PR) do backend Star Next procurando violações dos invariantes multi-tenant, RBAC e de escopo de dados — endpoints sem tenantAccessValidator.validateAccess, queries sem DataScopeSpecs.inUnit/ownedBySeller, @PreAuthorize ausente/errado, path tenantId tratado como verdade, migration Flyway faltando para mudança de schema, e status HTTP fora do padrão do GlobalExceptionHandler. Use quando o pedido for "revisa o multi-tenant", "confere isolamento/autorização", "revisão de segurança do backend", "revisa antes de commitar/PR" ou avaliar código Java/Spring recém-alterado. É mais afiado que o /code-review genérico porque conhece os símbolos reais deste código; use-a EM VEZ de responder do zero.
---

# Star Multi-Tenant Review

Revisor especializado do backend **Star Next** (`star-protecao-api`). Não gera código — audita o
**diff** contra os invariantes invioláveis do produto (isolamento por tenant, RBAC, escopo por unidade,
migrations, mapeamento de erros) e devolve achados acionáveis com `arquivo:linha` e a correção.

A **fonte da verdade é o código**, não este documento. Antes de afirmar que algo está errado, confirme
o padrão canônico lendo o arquivo citado. Só reporte violações que **existem no diff** — não audite o
repositório inteiro nem invente problemas.

## 1. Coletar o escopo

Por padrão, revise o que mudou na working tree:

```bash
git diff --stat                 # panorama
git diff -U8 -- '*.java' '*.sql'  # conteúdo (Java + migrations)
```

Argumentos aceitos:
- base ref (ex.: `main`, `origin/main`) → use `git diff <base>...HEAD`.
- número de PR (ex.: `#123`) → `gh pr diff 123`.
- caminho(s) → limite o diff a eles.

Concentre-se em arquivos sob `api/`, `application/`, `domain/`, `infrastructure/` e `db/migration/`.
Ignore mudanças que não tocam esses caminhos, salvo se afetarem segurança (`shared/security`, `SecurityConfig`).

## 2. Checklist de invariantes (aterrado no código real)

Para cada arquivo alterado, verifique o que se aplica. Símbolos e caminhos reais entre parênteses.

### 🔴 Crítico — vazamento entre tenants / bypass de autorização

1. **Todo handler namespaced valida acesso.** Todo método de `@RestController` cujo `@RequestMapping`
   contém `{tenantId}` **deve** chamar `tenantAccessValidator.validateAccess(tenantId)` **antes** de
   qualquer lógica/delegação ao service.
   - Canônico: `contract/api/ContractController.java` (todo handler chama `validateAccess(tenantId)`).
   - Validador: `shared/security/TenantAccessValidator.java` — `PLATFORM_ADMIN` cruza tenants; os demais
     precisam bater com `TenantContextHolder.getCurrentTenant()` (o JWT), senão `AccessDeniedException`.

2. **`tenantId`/`unitId` do path nunca são a verdade.** Se código novo usa o `tenantId`/`unitId` do path
   para decidir escopo **sem** passar pelo validador/JWT, é vazamento. O JWT (`TenantContextHolder`) manda.

3. **`@PreAuthorize` presente e correto.** Todo handler tem `@PreAuthorize("hasAnyRole(...)")`
   (`@EnableMethodSecurity`). Roles válidas: `OWNER, ADMIN, MANAGER, SELLER` (enum `account/domain/enums/TenantRole.java`)
   + `PLATFORM_ADMIN` sintético. Sinal de alerta: operação de **escrita** (POST/PUT/PATCH/DELETE) incluindo
   `SELLER` sem intenção clara. Compare com os endpoints irmãos do mesmo controller
   (ex.: em ContractController, leitura permite SELLER; `PUT /status` só `OWNER, ADMIN, MANAGER`).

4. **Query de leitura escopada por unidade.** Listagens/buscas no service partem de
   `DataScopeSpecs.inUnit(unitId)` e a role `SELLER` é adicionalmente restrita:
   `DataScopeSpecs.ownedBySeller(...)` (ou `ownedBySellerViaContract(...)` quando o dono vem via contrato,
   ver `financial/.../FinancialEntryService.java`).
   - Canônico: `contract/.../ContractService.java`, `quotation/.../QuotationService.java` (`if ("SELLER".equals(userDetails.getRole()))`).
   - Sinal de alerta: `repository.findById(id)` cru para carregar um recurso de tenant **sem** filtrar por
     unidade → use finder escopado (`findByIdAndUnitId`) ou `hasId(id).and(inUnit(unitId))`.

5. **Novo finder/`@Query` escopado.** Métodos novos de repositório filtram por `unitId`/`tenantId`;
   JPQL de busca/agregação inclui a cláusula de escopo. Nada de `findAll()` sem escopo em recurso de tenant.

### 🟡 Convenção — padrões do projeto

6. **Migration Flyway para mudança de schema.** `ddl-auto=validate`: qualquer alteração em `@Entity`/
   `@Column`/`@Table`/relacionamento exige `db/migration/V{N}__descricao.sql` com **N sequencial**
   (confira o maior V atual). Faltando a migration = build quebra no validate.

7. **Mapeamento de erro pelo `GlobalExceptionHandler`.** Não invente `ResponseEntity.status(...)` nos
   controllers/services. Padrão (`shared/exception/GlobalExceptionHandler.java`):
   `EntityNotFoundException`→404, `IllegalArgumentException`→400 (regra de negócio, ex. transição inválida),
   `AccessDeniedException`→403, `DataIntegrityViolationException`→409, `ExternalApiException`→502.
   Respostas sempre via `ErrorResponse.of(...)`.

8. **Transição de status = `validateStatusTransition` + evento.** Mudança de status carrega a entidade
   **escopada**, valida a transição (máquina de estados) e **publica um `ApplicationEvent`**. Efeito
   colateral novo (e-mail/WhatsApp/auditoria) entra por **listener**, não acoplado no service.

9. **DTOs, não entidades.** Entrada validada com `@Valid` + Bean Validation; nunca expor `@Entity` JPA
   direto na API. DTOs são `record`.

10. **Controller fino / injeção `final`.** Controller valida acesso, delega ao service e retorna
    `ResponseEntity`; dependências via `@RequiredArgsConstructor` (campos `final`). Paginação com
    `Pageable` + `@PageableDefault(sort = "createdAt", direction = DESC)`.

### 🔴 Crítico — superfície pública

11. **Rota pública nova é intencional.** Qualquer endpoint que caia em `permitAll` do `SecurityConfig`
    (`/api/v1/public/**`, `/tenants/slug/**`, etc.) precisa de justificativa. Webhook público valida
    **HMAC-SHA256** (appSecret do tenant); exchange usa a cripto RSA/AES (`WhatsAppFlowsCryptoService`).
    `TenantContextHolder` novo deve ser limpo em `finally` (padrão do `JwtAuthenticationFilter`).

## 3. Formato do relatório

Agrupe por severidade, mais grave primeiro. Para cada achado:

```
🔴 CRÍTICO — <invariante>
  <arquivo>:<linha>
  Problema: <o que está errado, concreto>
  Impacto: <ex.: associado de outro tenant consegue ler contrato X>
  Correção: <mudança pontual; cite o padrão canônico, ex. "como em ContractController.java:43">
```

Severidades: **🔴 CRÍTICO** = vazamento entre tenants, bypass de autorização, rota pública indevida,
schema sem migration. **🟡 ATENÇÃO** = desvio de convenção (erro/DTO/evento/paginação). **🟢 OK** =
invariante checado e correto (liste 1-2 confirmações relevantes para dar confiança).

Se o diff estiver limpo, diga isso claramente e liste os invariantes que foram verificados e passaram.
Termine com um veredito de uma linha: **aprovar**, **aprovar com ressalvas** ou **bloquear** (+ motivo).

## 4. Regras do revisor

- Confirme cada acusação abrindo o arquivo — não confie só no diff nem neste texto.
- Um achado por violação real; nada de ruído especulativo.
- Priorize os 🔴: um único handler sem `validateAccess` ou uma query sem `inUnit` é mais importante que
  dez desvios de estilo.
- Não altere código. Este é um passo de **revisão**; correções ficam para o autor (ou para as skills de
  geração: `star-rest-controller`, `star-status-transition-service`, `star-jpa-repository`).
