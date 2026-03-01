package br.com.starprotecaoai.starprotecaoapi.customer.api;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.infrastructure.CepLookupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/cep")
@RequiredArgsConstructor
public class CepController {

    private final CepLookupService cepLookupService;

    @GetMapping("/{cep}")
    public ResponseEntity<CepResponse> lookup(@PathVariable String cep) {
        return ResponseEntity.ok(cepLookupService.lookup(cep));
    }
}
