package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateUnitRequest(
    @NotBlank @Size(max = 255) String name,
    @Size(max = 512) String address,
    @Size(max = 100) String city,
    @Size(max = 2) String state,
    // Contato DA FILIAL, exibido na landing daquela unidade. Nulável: sem ele, a página cai no contato
    // do tenant — que numa rede regional é a matriz, e portanto o telefone errado.
    @Size(max = 20) String phone,
    @Size(max = 255) String email,
    // Pixel DESTA filial; em branco herda o da operadora. Cada filial pode rodar o próprio anúncio.
    @Size(max = 32) String metaPixelId,
    @Size(max = 32) String gaMeasurementId
) {}
