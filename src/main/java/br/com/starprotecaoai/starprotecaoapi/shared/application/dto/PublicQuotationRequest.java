package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Payload público de cotação. Só carrega o que o lead legitimamente informa: dados de contato,
 * endereço, placa e uso. O veículo (FIPE/marca/modelo/categoria) e todo o pricing são recomputados
 * no servidor via {@code VehicleLookupService} — valores monetários enviados pelo cliente são ignorados.
 * {@code clientCategory} é uma dica opcional para a categorização (o servidor cai em fallback se ausente).
 */
public record PublicQuotationRequest(
        @NotBlank String customerName,
        String customerEmail,
        @NotBlank String customerPhone,
        @NotBlank String cep,
        @NotBlank String street,
        @NotBlank String number,
        String complement,
        @NotBlank String neighborhood,
        @NotBlank String city,
        @NotBlank String state,
        @NotBlank String plate,
        @NotNull UsageType usageType,
        ClientCategory clientCategory,

        // Parâmetros de campanha lidos da query string pelo navegador. Só o cliente os conhece, então
        // aqui eles vêm do corpo mesmo — são dado de campanha, não de autorização, e o pior caso de um
        // valor forjado é sujar o relatório do próprio tenant. O @Size é o que importa: sem teto, um
        // endpoint ANÔNIMO aceitaria megabytes por campo e viraria vetor de inchaço do banco.
        // A ORIGEM (`source`) NÃO está aqui de propósito — quem a decide é o endpoint, não o payload.
        @Size(max = 100) String utmSource,
        @Size(max = 100) String utmMedium,
        @Size(max = 100) String utmCampaign,
        @Size(max = 100) String utmContent,
        @Size(max = 100) String utmTerm
) {}
