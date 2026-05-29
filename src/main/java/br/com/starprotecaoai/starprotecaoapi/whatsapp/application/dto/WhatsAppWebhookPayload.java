package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * Representa o payload recebido nos webhooks da Meta WhatsApp Cloud API.
 * Referência: https://developers.facebook.com/docs/whatsapp/cloud-api/webhooks/payload-examples
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WhatsAppWebhookPayload(
        String object,
        List<Entry> entry
) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Entry(
            String id,
            List<Change> changes
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Change(
            ChangeValue value,
            String field
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ChangeValue(
            @JsonProperty("messaging_product") String messagingProduct,
            Metadata metadata,
            List<Message> messages
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Metadata(
            @JsonProperty("display_phone_number") String displayPhoneNumber,
            @JsonProperty("phone_number_id") String phoneNumberId
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(
            String from,
            String id,
            String timestamp,
            String type,
            TextContent text,
            InteractiveContent interactive
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TextContent(String body) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record InteractiveContent(
            String type,
            @JsonProperty("nfm_reply") NfmReply nfmReply
    ) {}

    /** Payload de conclusão de Flow — type: nfm_reply. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record NfmReply(
            String name,
            String body,
            @JsonProperty("response_json") String responseJson
    ) {}
}
