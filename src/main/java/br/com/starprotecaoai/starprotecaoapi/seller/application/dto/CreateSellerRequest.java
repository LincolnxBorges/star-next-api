package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateSellerRequest(
        @NotBlank @Size(max = 255) String name,
        @NotBlank @Email @Size(max = 255) String email,
        @Phone String phone,
        @NotBlank @Size(min = 8, max = 100) String password,
        @Size(max = 100) String cargo
) {}
