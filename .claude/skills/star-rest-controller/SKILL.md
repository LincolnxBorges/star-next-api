---
name: star-rest-controller
description: Cria um endpoint REST fino no backend Star Next (Spring Boot 4) expondo um método de service existente, com namespacing multi-tenant `/api/v1/tenants/{tenantId}/units/{unitId}/...`, validação de acesso via TenantAccessValidator, `@PreAuthorize` por role, DTOs `@Valid`, documentação Swagger e teste de web layer (`@WebMvcTest`). Use quando o pedido for adicionar um endpoint HTTP a um controller (novo ou existente) sobre um caso de uso já implementado no service.
---

# Star REST Controller

Cria ou estende um **controller REST fino** que expõe um método de service já existente. O controller
é só um adapter HTTP: valida acesso multi-tenant, autoriza por role, valida o corpo e delega ao service.

Esta skill **NÃO** implementa lógica de negócio, service, repository nem entidade. Se o método de
service alvo ainda não existe, **pare e peça** para ele ser criado antes (ou aponte para a skill de service).

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `nome do módulo` (ex: `financial`) — deve existir em `src/main/java/.../<modulo>/`
2. `método do service` a expor (ex: `FinancialService.list(...)`) — deve **já existir**
3. `verbo HTTP` (GET/POST/PUT/PATCH/DELETE) e o `sufixo de rota` (ex: `/{entryId}/pay`)
4. `roles` do `@PreAuthorize` (ex: `OWNER, ADMIN, MANAGER`)

Entradas opcionais:

5. DTO de request/response (se já existem, reusar; se não, criar com base no contrato do método)
6. se o endpoint precisa do usuário autenticado (`@AuthenticationPrincipal CustomUserDetails`)

## Leituras obrigatórias (antes de gerar qualquer código)

1. `quotation/api/QuotationController.java` — **o padrão canônico** de controller fino.
2. `shared/security/TenantAccessValidator.java` — como validar acesso ao tenant.
3. `shared/security/CustomUserDetails.java` — o principal autenticado (userId, roles, platformAdmin).
4. `shared/exception/GlobalExceptionHandler.java` — tratamento central de erros (não duplicar try/catch).
5. O **service alvo** e sua assinatura real em `<modulo>/application/service/`.
6. Um par de DTOs reais: `quotation/application/dto/CreateQuotationRequest.java` (record + Bean Validation)
   e `quotation/application/dto/QuotationResponse.java`.
7. `references/controller-pattern.md` desta skill.

## Regras de implementação (invioláveis)

Do CLAUDE.md do backend — respeitar todas:

- **Rota namespaced**: `@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/<recurso>")`.
- **Primeira linha de todo handler**: `tenantAccessValidator.validateAccess(tenantId);`
  — antes de qualquer lógica. Nunca confiar em `tenantId`/`unitId` do path sem validar.
- **Autorização**: `@PreAuthorize("hasAnyRole(...)")` em cada handler com as roles informadas.
- **Injeção**: `@RequiredArgsConstructor`, campos `final` (o service e o `TenantAccessValidator`).
- **Controller fino**: sem regra de negócio; só adapta HTTP → service e devolve `ResponseEntity`.
- **DTOs**: entrada validada com `@Valid` + Bean Validation (records). Nunca expor entidade JPA direto.
- **Erros**: confiar no `GlobalExceptionHandler` — nada de try/catch nem montar `ErrorResponse` no controller.
- **Paginação** (listagens): `@PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable`.
- **Swagger**: `@Tag` na classe, `@Operation(summary = ...)` em cada handler.
- **Status HTTP**: `201 CREATED` em criação (`ResponseEntity.status(HttpStatus.CREATED)`), `200 OK` no resto.

Ver o esqueleto completo em `references/controller-pattern.md`.

## Destinos

- Controller: `src/main/java/.../<modulo>/api/<Modulo>Controller.java`
  — criar se não existir; se existir, **adicionar** o handler novo (nunca sobrescrever handlers existentes).
- DTOs (se necessário): `src/main/java/.../<modulo>/application/dto/<Nome>Request.java` / `<Nome>Response.java`
- Teste: `src/test/java/.../<modulo>/api/<Modulo>ControllerTest.java` (`@WebMvcTest`)

## Regras do teste de web layer

Usar `@WebMvcTest(<Modulo>Controller.class)` com o service e o `TenantAccessValidator` como mocks
(`@MockitoBean`), `MockMvc` para exercitar o endpoint. Mockito + AssertJ já estão no classpath.

Cobrir no mínimo:

1. caminho feliz: status HTTP correto + corpo esperado (delegando ao service mockado)
2. validação de corpo inválido → 400 (quando houver `@Valid`)
3. acesso negado: `TenantAccessValidator.validateAccess` lançando `AccessDeniedException` → 403
4. autorização: chamada sem role permitida (se testável no slice) — senão, documentar no `.http`

Observação: `@WebMvcTest` carrega a `SecurityConfig`; use `@WithMockUser(roles = ...)` para simular
papéis e configure o `TenantContextHolder`/principal conforme o padrão do projeto.

## Workflow recomendado

1. Validar entradas; confirmar que o método de service existe (ler a assinatura real).
2. Ler as leituras obrigatórias.
3. Reusar DTOs existentes; criar novos só se o contrato exigir.
4. Criar/estender o controller com o handler novo, seguindo todas as regras invioláveis.
5. Se o controller for novo, registrar o `@Tag` e o `@RequestMapping` namespaced.
6. Criar/atualizar o teste `@WebMvcTest`.
7. Validar: `./gradlew compileJava` e `./gradlew test --tests "*.<Modulo>ControllerTest"`.

## Guardrails

- Não implementar lógica de negócio no controller.
- Não criar/alterar service, repository ou entidade (fora de escopo — parar e pedir se faltar).
- Nunca omitir `tenantAccessValidator.validateAccess(tenantId)`.
- Nunca confiar em `tenantId`/`unitId` do path sem validar contra o JWT.
- Não duplicar tratamento de erro que já vive no `GlobalExceptionHandler`.
- Não expor entidade JPA no corpo; usar DTO de resposta.
- Não sobrescrever handlers existentes; adicionar o novo preservando os demais.
- Sempre `@PreAuthorize` — nenhum handler sem autorização explícita.

## Saída esperada

- controller criado/estendido em `<modulo>/api/<Modulo>Controller.java`
- DTOs reutilizados ou criados em `<modulo>/application/dto/`
- teste `@WebMvcTest` em `src/test/.../<modulo>/api/<Modulo>ControllerTest.java`
- `./gradlew compileJava` e o teste do controller passando
