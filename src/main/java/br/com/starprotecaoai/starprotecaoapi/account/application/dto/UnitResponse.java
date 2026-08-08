package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UnitResponse(
    UUID id,
    String slug,
    String name,
    String address,
    String city,
    String state,
    String phone,
    String email,
    // Nulos = a filial herda o pixel da operadora. O painel precisa distinguir "vazio" de "herdado".
    String metaPixelId,
    String gaMeasurementId,
    boolean active,
    // FALSO = a landing desta unidade captura lead mas NUNCA gera cotação (todo lookup cai em
    // FIPE_NOT_FOUND). O painel usa isto para alertar; sem o sinal, a falha é silenciosa.
    boolean hasPricingRules,
    OffsetDateTime createdAt,
    // WhatsApp Flows — configurado pelo OWNER/MANAGER no painel self-service
    String whatsappPhoneNumberId,
    boolean whatsappEnabled
) {}
