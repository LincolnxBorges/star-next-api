package br.com.starprotecaoai.starprotecaoapi.auth.application.service;

import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * Housekeeping da tabela {@code refresh_tokens}: sem isto ela cresce monotonicamente (cada login e cada
 * rotação de refresh inserem uma linha, e nada é apagado). Roda diariamente e remove os tokens já
 * expirados — os revogados dentro do TTL ficam para a detecção de reuso e caem quando expiram.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RefreshTokenCleanupJob {

    private final RefreshTokenRepository refreshTokenRepository;

    @Scheduled(cron = "${app.refresh-token-cleanup.cron:0 0 3 * * *}")
    @Transactional
    public void purgeExpiredTokens() {
        int deleted = refreshTokenRepository.deleteAllByExpiresAtBefore(OffsetDateTime.now());
        if (deleted > 0) {
            log.info("Refresh tokens expirados removidos: {}", deleted);
        }
    }
}
