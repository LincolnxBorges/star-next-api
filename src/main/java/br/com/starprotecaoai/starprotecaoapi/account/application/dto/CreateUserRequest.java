package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

/**
 * @param unitIds unidades às quais o usuário fica vinculado. Obrigatório (não vazio) para
 *                MANAGER e SELLER, cujo acesso é escopado por unidade: sem vínculo, o JWT nasce
 *                com {@code unit_ids} vazio, a listagem de unidades volta vazia e o painel não
 *                tem para onde levá-los. Ignorado para OWNER/ADMIN, que enxergam o tenant inteiro.
 */
public record CreateUserRequest(
    @NotBlank @Email String email,
    @NotBlank @Size(min = 8, max = 100) String password,
    @NotBlank @Size(max = 255) String fullName,
    @Size(max = 20) String phone,
    @NotNull TenantRole role,
    List<UUID> unitIds
) {}
