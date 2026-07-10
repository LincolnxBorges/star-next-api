package br.com.starprotecaoai.starprotecaoapi.auth.application.service;

import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Garante que o job de housekeeping remove os refresh tokens já expirados. */
@ExtendWith(MockitoExtension.class)
class RefreshTokenCleanupJobTest {

    @Mock RefreshTokenRepository refreshTokenRepository;

    @InjectMocks RefreshTokenCleanupJob job;

    @Test
    void purgeDeletesExpiredTokens() {
        when(refreshTokenRepository.deleteAllByExpiresAtBefore(any(OffsetDateTime.class))).thenReturn(3);

        job.purgeExpiredTokens();

        verify(refreshTokenRepository).deleteAllByExpiresAtBefore(any(OffsetDateTime.class));
    }
}
