package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.digitsOnly;

@Service
public class CepLookupService {

    private final RestClient restClient;
    private final CepCache cache;

    public CepLookupService(ObjectMapper objectMapper,
                            @Value("${app.cep.cache.max-entries:10000}") int cacheMaxEntries,
                            @Value("${app.cep.cache.ttl:PT24H}") Duration cacheTtl) {
        this.cache = new CepCache(cacheMaxEntries, cacheTtl);
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(3));
        requestFactory.setReadTimeout(Duration.ofSeconds(5));

        this.restClient = RestClient.builder()
                .baseUrl("https://viacep.com.br")
                .requestFactory(requestFactory)
                .messageConverters(converters -> {
                    converters.clear();
                    converters.add(new MappingJackson2HttpMessageConverter(objectMapper));
                })
                .build();
    }

    /**
     * @throws IllegalArgumentException CEP malformado — erro de entrada do chamador (400).
     * @throws EntityNotFoundException  CEP bem formado que não existe (404). São coisas diferentes:
     *                                  colapsar as duas em 400 fazia "não achei" parecer "você digitou
     *                                  errado", e o cliente não tinha como distinguir.
     * @throws ExternalApiException     ViaCep fora do ar (502).
     */
    public CepResponse lookup(String cep) {
        String cleanCep = digitsOnly(cep);
        if (cleanCep == null || cleanCep.length() != 8) {
            throw new IllegalArgumentException("CEP deve ter 8 dígitos");
        }

        // Cacheia acerto E erro: o abuso previsível é varrer números, e quase nenhum existe.
        var cached = cache.get(cleanCep);
        if (cached.isPresent()) {
            return cached.get().orElseThrow(() -> new EntityNotFoundException("CEP não encontrado"));
        }

        ViaCepResponse response;
        try {
            response = restClient.get()
                    .uri("/ws/{cep}/json/", cleanCep)
                    .retrieve()
                    .body(ViaCepResponse.class);
        } catch (RestClientException ex) {
            // ViaCep fora do ar / timeout: 502 em vez de 500 e sem esgotar threads
            throw new ExternalApiException("Falha ao consultar o CEP na ViaCep", ex);
        }

        if (response == null || response.erro()) {
            cache.putNotFound(cleanCep);
            throw new EntityNotFoundException("CEP não encontrado");
        }

        CepResponse result = new CepResponse(
                response.cep(),
                response.logradouro(),
                response.bairro(),
                response.localidade(),
                response.uf()
        );
        cache.putFound(cleanCep, result);
        return result;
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
