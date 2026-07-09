package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

/**
 * Payload decifrado recebido da Meta no exchange endpoint durante a interação do Flow.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FlowExchangeRequest(
        String version,
        String action,
        String screen,
        @JsonProperty("flow_token") String flowToken,
        Map<String, Object> data
) {
    public boolean isPing() { return "ping".equals(action); }
    public boolean isInit() { return "INIT".equals(action); }
    public boolean isDataExchange() { return "data_exchange".equals(action); }

    public String dataAsString(String key) {
        Object v = data != null ? data.get(key) : null;
        return v != null ? v.toString() : null;
    }
}
