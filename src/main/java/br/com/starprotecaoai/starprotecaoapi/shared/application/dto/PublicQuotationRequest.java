package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.CEP;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Placa;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.UF;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import jakarta.validation.constraints.Email;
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
 * <h2>Formato: o servidor não pode delegar isso ao navegador</h2>
 * As mesmas regras já rodavam em dois lugares — no zod da landing e nos validadores do
 * {@code QuotationController} autenticado — e em <b>nenhum</b> deles no caminho público: o
 * {@code PublicQuotationService} constrói {@code CreateQuotationRequest}/{@code CaptureLeadRequest}
 * em código, e Bean Validation de parâmetro não roda (não há {@code @Validated} neste projeto).
 * Resultado: a única coisa que impedia duas APIs pagas de rodarem com uma placa inválida era
 * JavaScript no cliente — que um chamador direto simplesmente não executa.
 *
 * <p>Espelhar aqui não aperta o funil para o visitante: a landing recusa os mesmos valores antes,
 * inline. Quem passa a ser recusado é o tráfego que nunca abriu o formulário.
 *
 * <p>Reusa os validadores da casa ({@code shared/validation}) em vez de regex solto — eles
 * normalizam antes de checar (placa em maiúsculas sem hífen, telefone e CEP só com dígitos) e tratam
 * nulo/vazio como válido, deixando a obrigatoriedade inteira por conta do {@code @NotBlank}.
 * {@code @UF} é o único mais estrito que o cliente, que hoje só confere o tamanho 2.
 */
public record PublicQuotationRequest(
        @NotBlank @Size(max = 255) String customerName,
        @Email @Size(max = 255) String customerEmail,
        @NotBlank @Phone @Size(max = 20) String customerPhone,
        @NotBlank @CEP @Size(max = 9) String cep,
        @NotBlank @Size(max = 255) String street,
        @NotBlank @Size(max = 20) String number,
        @Size(max = 100) String complement,
        @NotBlank @Size(max = 100) String neighborhood,
        @NotBlank @Size(max = 100) String city,
        @NotBlank @UF @Size(max = 2) String state,
        @NotBlank @Placa @Size(max = 8) String plate,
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
        @Size(max = 100) String utmTerm,

        /**
         * Caixa "aceito receber avisos por WhatsApp" do formulário (V55). Ausente = não marcou.
         *
         * <p>Vem do corpo, como os UTM, porque só o cliente sabe o que a pessoa marcou — mas ao
         * contrário deles <b>não é dado de campanha</b>: é o consentimento que a Meta exige para
         * disparar template HSM. Por isso o campo diz apenas <i>se</i> marcou; <i>de onde</i> veio
         * ({@code FUNIL_PUBLICO}) é o endpoint que carimba, nunca o payload.
         *
         * <p>Só surte efeito quando o associado é <b>criado</b> nesta requisição. Endpoint anônimo que
         * pudesse ligar o WhatsApp de um cadastro existente seria um jeito de terceiros fazerem a
         * operadora mandar mensagem a um associado — ver {@code CustomerService#findOrCreateByEmail}.
         *
         * <p>No caminho de <b>lead</b> (veículo não cotável) ele se perde, e tudo bem: lead não vira
         * {@code Customer} e é o vendedor quem faz o primeiro contato, à mão.
         */
        Boolean whatsappOptIn
) {}
