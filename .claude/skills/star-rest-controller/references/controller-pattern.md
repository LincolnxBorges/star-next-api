# Controller Pattern (Star Next backend)

Padrão real de `quotation/api/QuotationController.java`. Reproduza exatamente esta estrutura.

## Esqueleto da classe

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.api;

import br.com.starprotecaoai.starprotecaoapi.<modulo>.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.<modulo>.application.service.<Modulo>Service;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/<recurso>")
@RequiredArgsConstructor
@Tag(name = "<Nome legível>", description = "<descrição>")
public class <Modulo>Controller {

    private final <Modulo>Service <modulo>Service;
    private final TenantAccessValidator tenantAccessValidator;

    // ----- CRIAÇÃO (201) -----
    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Criar <recurso>")
    public ResponseEntity<<X>Response> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody Create<X>Request request) {
        tenantAccessValidator.validateAccess(tenantId);          // SEMPRE primeiro
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(<modulo>Service.create(tenantId, unitId, userDetails.getUserId(), request));
    }

    // ----- LISTAGEM PAGINADA (200) -----
    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar <recurso>")
    public ResponseEntity<Page<<X>Response>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(<modulo>Service.list(unitId, userDetails, pageable));
    }

    // ----- AÇÃO / MUDANÇA DE STATUS (200) -----
    @PutMapping("/{id}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Atualizar status de <recurso>")
    public ResponseEntity<<X>Response> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID id,
            @Valid @RequestBody UpdateStatusRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(<modulo>Service.updateStatus(unitId, id, request));
    }
}
```

## Pontos não negociáveis

1. `tenantAccessValidator.validateAccess(tenantId)` é a **primeira** instrução de todo handler.
2. Todo handler tem `@PreAuthorize` com roles explícitas.
3. Sem try/catch — erros sobem para o `GlobalExceptionHandler`.
4. `@AuthenticationPrincipal CustomUserDetails userDetails` só quando o service precisa do usuário
   (ex: escopo `SELLER`, autor da ação).
5. Criação → `201`; demais → `200`.
6. Só adaptação HTTP; nenhuma regra de negócio.

## DTO de request (record + Bean Validation)

Estilo de `CreateQuotationRequest.java`:

```java
public record Create<X>Request(
    @NotBlank String nome,
    @NotNull BigDecimal valor,
    @NotNull @Valid AlgumSubRequest sub,
    UUID opcionalId
) {}
```

Validadores custom já existentes no projeto: `@CPF`, `@Phone`, `@Placa`, `@CEP`, `@UF`
(em `shared/validation/`). Reuse-os quando o campo casar.

## Teste de web layer (`@WebMvcTest`)

```java
@WebMvcTest(<Modulo>Controller.class)
class <Modulo>ControllerTest {

    @Autowired MockMvc mockMvc;
    @MockitoBean <Modulo>Service service;
    @MockitoBean TenantAccessValidator tenantAccessValidator;

    @Test
    @WithMockUser(roles = "ADMIN")
    void createReturns201() throws Exception {
        // given: service.create(...) devolve um <X>Response
        // when/then: mockMvc.perform(post(...).content(json)).andExpect(status().isCreated())
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void deniesWhenTenantAccessFails() throws Exception {
        doThrow(new AccessDeniedException("Tenant access denied"))
            .when(tenantAccessValidator).validateAccess(any());
        // then: status().isForbidden()
    }
}
```
