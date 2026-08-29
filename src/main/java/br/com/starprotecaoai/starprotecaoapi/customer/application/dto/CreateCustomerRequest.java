package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.CPF;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateCustomerRequest(
    @NotBlank @Size(max = 255) String name,
    @NotBlank @Email @Size(max = 255) String email,
    @NotBlank @Phone String phone,
    @CPF String cpf,
    @NotNull @Valid CreateCustomerAddressRequest address,

    /**
     * Consentimento do associado para receber WhatsApp (V55). Nulo/ausente = não consentiu.
     *
     * <p>É um {@code Boolean}, e não um {@code boolean}, porque nem todo chamador tem opinião: o
     * WhatsApp Flows e o painel constroem este DTO sem checkbox nenhum, e "não perguntei" precisa ser
     * distinguível de "perguntei e a pessoa disse não".
     *
     * <p>⚠️ <b>Só vale na CRIAÇÃO.</b> O {@code findOrCreateByEmail} é não-destrutivo e ignora este
     * campo para associado já existente — por design, não por esquecimento: o funil público é anônimo,
     * e qualquer um que digitasse o e-mail de um associado poderia ligar o WhatsApp dele e usar a
     * operadora para lhe mandar mensagem.
     */
    Boolean whatsappOptIn
) {}
