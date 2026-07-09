package br.com.starprotecaoai.starprotecaoapi.shared.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EncryptionServiceTest {

    // base64 de 32 bytes (AES-256)
    private final EncryptionService service =
            new EncryptionService("MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=");

    @Test
    void encryptThenDecrypt_roundTrips() {
        String plain = "EAAGxxxx-meta-access-token-value";
        String enc = service.encrypt(plain);

        assertThat(enc).isNotEqualTo(plain);
        assertThat(service.decrypt(enc)).isEqualTo(plain);
    }

    @Test
    void encryption_isNonDeterministic() {
        // IV aleatório: o mesmo texto plano gera ciphertexts diferentes
        assertThat(service.encrypt("same-value")).isNotEqualTo(service.encrypt("same-value"));
    }

    @Test
    void constructor_rejectsKeyThatIsNot32Bytes() {
        assertThatThrownBy(() -> new EncryptionService("dGVzdA==")) // "test" = 4 bytes
                .isInstanceOf(IllegalStateException.class);
    }
}
