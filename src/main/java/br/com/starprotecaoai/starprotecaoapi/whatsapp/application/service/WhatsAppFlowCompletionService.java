package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.FlowCompletionData;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Cria a Quotation a partir dos dados coletados pelo WhatsApp Flow.
 * Chamado quando o usuário conclui o Flow (nfm_reply com action: complete).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WhatsAppFlowCompletionService {

    /**
     * CEP placeholder usado quando o endereço não é coletado no Flow.
     * A @CEP constraint só dispara via @Valid em controllers — chamadas diretas ao service
     * não executam Bean Validation. O endereço pode ser atualizado pelo vendedor depois.
     */
    private static final String PLACEHOLDER_CEP = "00000000";

    private final QuotationService quotationService;
    private final WhatsAppFlowSessionService sessionService;
    private final WhatsAppCloudApiClient cloudApiClient;
    private final ObjectMapper objectMapper;
    private final VehicleLookupService vehicleLookupService;

    /**
     * Processa a conclusão de um Flow: deserializa os dados, cria a cotação
     * e envia confirmação ao cliente.
     *
     * @param unit       Unit identificada pelo phone_number_id do webhook
     * @param tenant     Tenant da unit
     * @param fromPhone  Número WhatsApp do cliente (campo "from" do webhook)
     * @param responseJson  JSON bruto do nfm_reply.response_json
     */
    @Transactional
    public void process(Unit unit, Tenant tenant, String fromPhone, String responseJson) {
        FlowCompletionData data = deserialize(responseJson);
        if (data == null) {
            log.error("Falha ao deserializar response_json do Flow de {}", fromPhone);
            sendErrorMessage(unit, tenant, fromPhone);
            return;
        }

        if (data.flowToken() == null) {
            log.error("flow_token ausente no response_json de {}", fromPhone);
            sendErrorMessage(unit, tenant, fromPhone);
            return;
        }

        // Reivindica a sessão atomicamente: exige PENDING, não-expirada, e mesma unit/telefone do webhook.
        // As reentregas de webhook da Meta viram no-op idempotente (claim=false) → sem cotação duplicada.
        if (!sessionService.claimForCompletion(data.flowToken(), unit.getId(), fromPhone)) {
            log.warn("Sessão do Flow não reivindicável (inexistente/expirada/já concluída ou unit/telefone "
                    + "divergentes): flowToken={}, phone={}", data.flowToken(), fromPhone);
            return;
        }

        QuotationResponse quotation;
        try {
            CreateQuotationRequest request = buildQuotationRequest(data, fromPhone, unit, tenant);
            quotation = quotationService.create(tenant.getId(), unit.getId(), null, request,
                    TrafficOrigin.whatsappFlow());
            log.info("Cotação criada via WhatsApp Flow: id={}, cliente={}", quotation.id(), fromPhone);
        } catch (Exception e) {
            log.error("Falha ao criar cotação do Flow para {}: {}", fromPhone, e.getMessage(), e);
            sendErrorMessage(unit, tenant, fromPhone);
            return;
        }

        sessionService.completeSession(data.flowToken(), quotation.id());
        sendConfirmationMessage(unit, tenant, fromPhone, data.nome(), quotation.id().toString().substring(0, 8).toUpperCase());
    }

    // --- helpers ---

    private CreateQuotationRequest buildQuotationRequest(FlowCompletionData data, String fromPhone,
                                                         Unit unit, Tenant tenant) {
        // Recalcula veículo + pricing NO SERVIDOR a partir da placa (FIPE, blacklist, limite, regra).
        // NUNCA confiar em fipeValue/mensalidade/adesão que voltaram do dispositivo do cliente pelo
        // response_json — poderiam vir adulterados. Mesmo padrão do endpoint HTTP público (PublicController).
        ClientCategory clientCategory = switch (parseCategory(data.categoria())) {
            case MOTO -> ClientCategory.MOTO;
            case UTILITARIO -> ClientCategory.UTILITARIO;
            default -> ClientCategory.LEVE;
        };
        VehicleLookupResponse lookup = vehicleLookupService.lookup(tenant.getId(), unit.getId(),
                new VehicleLookupRequest(safe(data.placa()), clientCategory, parseUsageType(data.tipoUso())));
        if (!lookup.success()) {
            throw new IllegalArgumentException(lookup.errorMessage() != null
                    ? lookup.errorMessage() : "Não foi possível cotar este veículo");
        }
        VehicleResponse vehicle = lookup.vehicle();
        PricingCalculationResult pricing = lookup.pricing();

        // Endereço placeholder — Bean Validation não dispara em chamadas diretas ao service.
        CreateCustomerAddressRequest address = new CreateCustomerAddressRequest(
                PLACEHOLDER_CEP, "Pendente", "S/N", null, null, null, null);

        String phone = (data.telefone() != null && !data.telefone().isBlank()) ? data.telefone() : fromPhone;
        // Placeholder único por lead sem e-mail (evita colapsar leads num só Customer).
        String email = (data.email() != null && !data.email().isBlank())
                ? data.email()
                : "lead+" + UUID.randomUUID() + "@semcadastro.com";

        return new CreateQuotationRequest(
                safe(data.nome()),
                email,
                phone,
                data.cpf(),
                address,
                vehicle.plate(), vehicle.brand(), vehicle.model(), vehicle.year(),
                vehicle.fipeValue(), vehicle.fipeCode(), vehicle.fuel(), vehicle.color(),
                vehicle.category(), parseUsageType(data.tipoUso()),
                pricing.monthlyFee(), pricing.participationQuota(),
                pricing.adesao(), pricing.adesaoComDesconto(),
                null,   // sellerId — round-robin
                "Lead captado via WhatsApp Flow",
                // Sem opt-in de WhatsApp (V55), apesar de a cotação ter sido preenchida DENTRO do
                // WhatsApp. A conversa iniciada pelo associado abre a janela de 24h, mas a Meta pede
                // consentimento explícito para os templates que este módulo dispara depois — e a caixa
                // de aceite teria de existir no Flow, que é definido no Business Manager do tenant,
                // fora deste repositório. Inferir o "sim" aqui seria fabricar a prova de consentimento.
                null
        );
    }

    private void sendConfirmationMessage(Unit unit, Tenant tenant, String fromPhone,
                                         String nome, String quotationRef) {
        String nomeDisplay = (nome != null && !nome.isBlank()) ? nome.split(" ")[0] : "cliente";
        String message = String.format(
                "Olá, %s! Sua cotação foi registrada com sucesso (Ref: %s). " +
                "Em breve um de nossos consultores entrará em contato. Obrigado!",
                nomeDisplay, quotationRef);
        cloudApiClient.sendTextMessage(
                unit.getWhatsappPhoneNumberId(),
                tenant.getWhatsappAccessToken(),
                fromPhone,
                message);
    }

    private void sendErrorMessage(Unit unit, Tenant tenant, String fromPhone) {
        cloudApiClient.sendTextMessage(
                unit.getWhatsappPhoneNumberId(),
                tenant.getWhatsappAccessToken(),
                fromPhone,
                "Ocorreu um erro ao registrar sua cotação. " +
                "Por favor, entre em contato conosco para que possamos ajudá-lo.");
    }

    private FlowCompletionData deserialize(String json) {
        try {
            return objectMapper.readValue(json, FlowCompletionData.class);
        } catch (Exception e) {
            log.error("Erro ao deserializar FlowCompletionData: {}", e.getMessage());
            return null;
        }
    }

    private VehicleCategory parseCategory(String value) {
        if (value == null) return VehicleCategory.NORMAL;
        try {
            return VehicleCategory.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            return VehicleCategory.NORMAL;
        }
    }

    private UsageType parseUsageType(String value) {
        if (value == null) return UsageType.PARTICULAR;
        try {
            return UsageType.valueOf(value.toUpperCase());
        } catch (IllegalArgumentException e) {
            return UsageType.PARTICULAR;
        }
    }

    private String safe(String value) {
        return (value != null && !value.isBlank()) ? value.strip() : "N/A";
    }
}
