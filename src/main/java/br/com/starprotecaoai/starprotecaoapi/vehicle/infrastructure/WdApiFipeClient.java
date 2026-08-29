package br.com.starprotecaoai.starprotecaoapi.vehicle.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;

@Component
public class WdApiFipeClient {

    private final RestClient restClient;
    private final String token;

    /**
     * @param restClientBuilder o <b>bean</b> auto-configurado, nunca {@code RestClient.builder()} —
     *                          ver o construtor do {@code PowerCrmClient}. Este é o segundo salto do
     *                          mesmo lookup de placa, na mesma thread de request do funil público.
     */
    public WdApiFipeClient(
            RestClient.Builder restClientBuilder,
            @Value("${app.wdapi.base-url:https://wdapi2.com.br}") String baseUrl,
            @Value("${app.wdapi.token:}") String token) {
        this.restClient = restClientBuilder
                .baseUrl(baseUrl)
                .build();
        this.token = token;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WdApiResponse(
            String marca,
            String modelo,
            String anoModelo,
            String cor,
            String combustivel,
            FipeData fipe,
            String mensagemRetorno
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FipeData(
            List<FipeEntry> dados
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FipeEntry(
            @JsonProperty("codigo_fipe") String codigoFipe,
            @JsonProperty("texto_valor") String textoValor,
            @JsonProperty("texto_modelo") String textoModelo,
            String combustivel,
            int score
    ) {}

    public WdApiResponse lookupPlate(String plate) {
        try {
            return restClient.get()
                    .uri("/consulta/{plate}/{token}", plate, token)
                    .retrieve()
                    .body(WdApiResponse.class);
        } catch (Exception e) {
            // Mensagem FIXA: a de e (ResourceAccessException) inclui a URL completa com o token no path,
            // que vazaria no log e no corpo do 502. A causa fica só no stacktrace (cause).
            throw new ExternalApiException("WDAPI FIPE request failed", e);
        }
    }
}
