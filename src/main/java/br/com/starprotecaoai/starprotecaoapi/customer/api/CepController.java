package br.com.starprotecaoai.starprotecaoapi.customer.api;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.infrastructure.CepLookupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cep")
@RequiredArgsConstructor
@Tag(name = "CEP", description = "Consulta de endereços por CEP")
public class CepController {

    private final CepLookupService cepLookupService;

    @GetMapping("/{cep}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Consultar endereço por CEP")
    public ResponseEntity<CepResponse> lookup(@PathVariable String cep) {
        return ResponseEntity.ok(cepLookupService.lookup(cep));
    }
}
