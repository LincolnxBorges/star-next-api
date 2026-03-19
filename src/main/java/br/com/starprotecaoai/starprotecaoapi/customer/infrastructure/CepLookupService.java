package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.digitsOnly;

@Service
public class CepLookupService {

    private final RestClient restClient;

    public CepLookupService(ObjectMapper objectMapper) {
        this.restClient = RestClient.builder()
                .baseUrl("https://viacep.com.br")
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    public CepResponse lookup(String cep) {
        String cleanCep = digitsOnly(cep);
        if (cleanCep == null || cleanCep.length() != 8) {
            throw new IllegalArgumentException("CEP deve ter 8 dígitos");
        }

        ViaCepResponse response = restClient.get()
                .uri("/ws/{cep}/json/", cleanCep)
                .retrieve()
                .body(ViaCepResponse.class);

        if (response == null || response.erro()) {
            throw new IllegalArgumentException("CEP não encontrado");
        }

        return new CepResponse(
                response.cep(),
                response.logradouro(),
                response.bairro(),
                response.localidade(),
                response.uf()
        );
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record ViaCepResponse(
            String cep,
            String logradouro,
            String bairro,
            String localidade,
            String uf,
            @JsonProperty("erro") boolean erro
    ) {}
}
