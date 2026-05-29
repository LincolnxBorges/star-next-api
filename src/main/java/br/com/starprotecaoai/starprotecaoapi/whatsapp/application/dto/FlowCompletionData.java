package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Dados deserializados do response_json recebido no nfm_reply quando o usuário
 * conclui o Flow (clica em confirmar na TELA_RESUMO).
 *
 * Todos os campos são opcionais na deserialização pois o response_json
 * depende do que o Flow JSON inclui no payload da action complete.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FlowCompletionData(

        @JsonProperty("flow_token")
        String flowToken,

        // Dados pessoais (TELA_DADOS_PESSOAIS)
        String nome,
        String cpf,
        String email,
        String telefone,

        // Dados do veículo (TELA_PLACA + TELA_VEICULO)
        String placa,
        String marca,
        String modelo,
        String ano,
        @JsonProperty("fipe_value")       String fipeValue,
        @JsonProperty("fipe_codigo")      String fipeCodigo,
        String categoria,
        @JsonProperty("tipo_uso")         String tipoUso,

        // Valores calculados (TELA_VEICULO → pricing)
        @JsonProperty("mensalidade_raw")      String mensalidadeRaw,
        @JsonProperty("participacao_raw")     String participacaoRaw,
        @JsonProperty("adesao_raw")           String adesaoRaw,
        @JsonProperty("adesao_desconto_raw")  String adesaoDescontoRaw
) {}
