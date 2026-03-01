package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

public record CepResponse(
    String cep,
    String street,
    String neighborhood,
    String city,
    String state
) {}
