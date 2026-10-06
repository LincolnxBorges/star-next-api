package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.CPF;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Placa;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateQuotationRequest(
    // Customer data
    @NotBlank String customerName,
    @NotBlank @Email String customerEmail,
    @NotBlank @Phone String customerPhone,
    @CPF String customerCpf,
    @NotNull @Valid CreateCustomerAddressRequest customerAddress,

    // Vehicle data (from lookup)
    @NotBlank @Placa String plate,
    @NotBlank String brand,
    @NotBlank String model,
    @NotBlank String year,
    @NotNull @Positive BigDecimal fipeValue,
    @NotBlank String fipeCode,
    String fuel,
    String color,
    @NotNull VehicleCategory category,
    @NotNull UsageType usageType,

    /*
     * Preço. O servidor decide, não o corpo: quando existe PricingRule para unidade + categoria + FIPE,
     * mensalidade e adesão vêm dela e estes dois campos são ignorados. Só sem regra, e só para
     * OWNER/ADMIN/MANAGER, eles valem como entrada manual (fallback do painel quando o lookup falha);
     * `adhesionFee` nulo = sem adesão. O desconto do tenant é aplicado sobre a adesão no servidor, e a
     * participação não é campo: é sempre FIPE x taxa do tenant.
     */
    @PositiveOrZero BigDecimal monthlyFee,
    @PositiveOrZero BigDecimal adhesionFee,

    // Optional
    UUID sellerId,
    String notes,

    /**
     * Consentimento do associado para receber WhatsApp (V55), repassado ao {@code Customer} — e só
     * quando ele é <b>criado</b> nesta cotação. Ver {@code CreateCustomerRequest#whatsappOptIn}.
     *
     * <p>A ORIGEM do consentimento não vem daqui, pelo mesmo motivo de {@code source} não vir: ela é
     * derivada do {@code TrafficOrigin} montado pelo endpoint. Deixar o payload declarar "foi o
     * associado que marcou" tornaria a prova de consentimento auto-atestada por quem quer que chame.
     */
    Boolean whatsappOptIn
) {}
