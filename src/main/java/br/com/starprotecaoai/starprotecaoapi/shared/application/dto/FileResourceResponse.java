package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record FileResourceResponse(
        UUID id,
        String url,
        String filename,
        String contentType,
        long size,
        OffsetDateTime createdAt
) {}
