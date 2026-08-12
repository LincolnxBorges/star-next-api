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
 *
 * <h2>Todo campo tem teto, não só os UTM</h2>
 * Este endpoint é <b>anônimo</b>: sem {@code @Size}, um {@code customerName} de 1 MB passa a validação,
 * chega ao {@code VehicleLookupService} e <b>queima as duas APIs pagas</b> antes de o insert estourar
 * {@code DataIntegrityViolationException} → 409. Era o jeito mais barato de gastar crédito de API por
 * requisição, consumindo um balde só do freio. O caso benigno é o que mais aparece: quem digita
 * {@code SPO} no campo de UF recebia 409 "restrição violada" em vez de 400 dizendo qual campo errou.
 *
 * <p><b>Os limites são o MENOR entre os dois destinos</b>, porque o mesmo payload tem duas saídas: com
 * o veículo cotável ele vira {@code customers}/{@code customer_addresses}; sem, vira {@code leads}. Em
 * {@code complement}, {@code neighborhood} e {@code city} as duas divergem — {@code leads} aceita 255 e
 * {@code customer_addresses} só 100 (V13). Espelhar os 255 de {@code leads} manteria o bug vivo no
 * caminho da cotação, com o agravante de o valor passar a depender do resultado do lookup.
 *
 * <p>Validar <b>formato</b> (regex de placa, CEP, telefone) está fora daqui de propósito: é outra
 * decisão de produto — quanto o funil rejeita na entrada versus quanto o vendedor corrige depois.
 */
public record PublicQuotationRequest(
        @NotBlank @Size(max = 255) String customerName,
        @Size(max = 255) String customerEmail,
        @NotBlank @Size(max = 20) String customerPhone,
        @NotBlank @Size(max = 9) String cep,
        @NotBlank @Size(max = 255) String street,
        @NotBlank @Size(max = 20) String number,
        @Size(max = 100) String complement,
        @NotBlank @Size(max = 100) String neighborhood,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @Size(max = 2) String state,
        @NotBlank @Size(max = 8) String plate,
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
