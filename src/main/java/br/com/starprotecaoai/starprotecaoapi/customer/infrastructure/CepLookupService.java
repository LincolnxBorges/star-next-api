package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
@RequiredArgsConstructor
public class CepLookupService {

    private final RestClient.Builder restClientBuilder;

    public CepResponse lookup(String cep) {
        String cleanCep = cep.replaceAll("\\D", "");
        if (cleanCep.length() != 8) {
            throw new IllegalArgumentException("CEP must have 8 digits");
        }

        RestClient restClient = restClientBuilder.build();
        ViaCepResponse response = restClient.get()
                .uri("https://viacep.com.br/ws/{cep}/json/", cleanCep)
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
