package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.digitsOnly;

@Service
public class CepLookupService {

    private final RestClient restClient;

    public CepLookupService(RestClient.Builder restClientBuilder) {
        this.restClient = restClientBuilder
                .baseUrl("https://viacep.com.br")
                .build();
    }

    public CepResponse lookup(String cep) {
        String cleanCep = digitsOnly(cep);
        if (cleanCep == null || cleanCep.length() != 8) {
            throw new IllegalArgumentException("CEP must have 8 digits");
        }

        ViaCepResponse response = restClient.get()
                .uri("/ws/{cep}/json/", cleanCep)
                .retrieve()
                .body(ViaCepResponse.class);

        if (response == null || response.erro()) {
            throw new IllegalArgumentException("CEP not found");
        }

        return new CepResponse(
                response.cep(),
                response.logradouro(),
                response.bairro(),
                response.localidade(),
                response.uf()
        );
    }

    private record ViaCepResponse(
            String cep,
            String logradouro,
            String bairro,
            String localidade,
            String uf,
            @JsonProperty("erro") boolean erro
    ) {}
}
