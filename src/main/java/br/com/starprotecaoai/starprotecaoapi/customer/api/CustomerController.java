package br.com.starprotecaoai.starprotecaoapi.customer.api;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerService;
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
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/**
 * Decisão de produto: a carteira de clientes é <b>compartilhada por unidade</b> (modelo associativista),
 * não carteira individual por vendedor. Por isso o SELLER <b>vê e cria</b> clientes da sua unidade, mas
 * <b>não edita</b> cadastros (PUT de cliente/endereço restrito a OWNER/ADMIN) — evita que um vendedor
 * altere dados de clientes de colegas. O acesso de leitura em massa fica coberto pela auditoria.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/customers")
@RequiredArgsConstructor
@Tag(name = "Clientes", description = "Gerenciamento de clientes")
public class CustomerController {

    private final CustomerService customerService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'SELLER')")
    @Operation(summary = "Criar cliente")
    public ResponseEntity<CustomerResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreateCustomerRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(customerService.create(tenantId, unitId, request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar clientes")
    public ResponseEntity<Page<CustomerResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) String search,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(customerService.list(unitId, search, pageable));
    }

    @GetMapping("/{customerId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar cliente por ID")
    public ResponseEntity<CustomerResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(customerService.getById(unitId, customerId));
    }

    @PutMapping("/{customerId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Atualizar cliente")
    public ResponseEntity<CustomerResponse> update(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @Valid @RequestBody UpdateCustomerRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(customerService.update(unitId, customerId, request));
    }

    @DeleteMapping("/{customerId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Excluir cliente")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        customerService.delete(unitId, customerId);
        return ResponseEntity.noContent().build();
    }

    // --- Address sub-resource ---

    @PostMapping("/{customerId}/addresses")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'SELLER')")
    @Operation(summary = "Adicionar endereço ao cliente")
    public ResponseEntity<CustomerAddressResponse> addAddress(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @Valid @RequestBody CreateCustomerAddressRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(customerService.addAddress(unitId, customerId, request));
    }

    @GetMapping("/{customerId}/addresses")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar endereços do cliente")
    public ResponseEntity<List<CustomerAddressResponse>> listAddresses(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(customerService.listAddresses(unitId, customerId));
    }

    @PutMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Atualizar endereço do cliente")
    public ResponseEntity<CustomerAddressResponse> updateAddress(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @PathVariable UUID addressId,
            @Valid @RequestBody UpdateCustomerAddressRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(customerService.updateAddress(unitId, customerId, addressId, request));
    }

    @DeleteMapping("/{customerId}/addresses/{addressId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Excluir endereço do cliente")
    public ResponseEntity<Void> deleteAddress(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @PathVariable UUID addressId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        customerService.deleteAddress(unitId, customerId, addressId);
        return ResponseEntity.noContent().build();
    }
}
