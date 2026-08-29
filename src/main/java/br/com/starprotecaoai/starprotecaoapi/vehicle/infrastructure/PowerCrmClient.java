package br.com.starprotecaoai.starprotecaoapi.vehicle.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class PowerCrmClient {

    private final RestClient restClient;

    /**
     * @param restClientBuilder o <b>bean</b> auto-configurado, nunca {@code RestClient.builder()}. É
     *                          dele que vêm os timeouts de {@code spring.http.clients.*}. Aqui o
     *                          argumento é mais forte que num job: o lookup de placa roda na thread de
     *                          <b>request</b> do funil público de cotação — sem teto, uma PowerCRM
     *                          lenta segura uma thread do Tomcat com o associado olhando para o
     *                          spinner. O {@code HttpClientTimeoutArchitectureTest} trava a regra.
     */
    public PowerCrmClient(
            RestClient.Builder restClientBuilder,
            @Value("${app.powercrm.base-url:https://api.powercrm.com.br}") String baseUrl,
            @Value("${app.powercrm.api-key:}") String apiKey) {
        this.restClient = restClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PlateResponse(
            String mensagem,
            String brand,
            Integer brandId,
            String year,
            String fuel,
            String color,
            String vehicleType,
            String codFipe,
            String chassi,
            String city,
            String uf,
            String error
    ) {
        public boolean isSuccess() {
            return "ok".equalsIgnoreCase(mensagem) && error == null;
        }
    }

    public PlateResponse lookupPlate(String plate) {
        try {
            return restClient.get()
                    .uri("/api/quotation/plates/{plate}", plate)
                    .retrieve()
                    .body(PlateResponse.class);
        } catch (Exception e) {
            throw new ExternalApiException("PowerCRM API error: " + e.getMessage(), e);
        }
    }
}
