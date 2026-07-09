package br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

/**
 * Implementa a criptografia obrigatória do WhatsApp Flows (Meta).
 *
 * Fluxo de decifração (request da Meta → seu servidor):
 *   1. RSA/OAEP decifra a chave AES contida em encrypted_aes_key
 *   2. AES/GCM decifra o payload contido em encrypted_flow_data
 *
 * Fluxo de cifragem (resposta do seu servidor → Meta):
 *   1. IV é invertido (XOR 0xFF)
 *   2. AES/GCM cifra o JSON de resposta com o IV invertido
 *
 * Referência: https://developers.facebook.com/docs/whatsapp/flows/guides/implementingyourflowendpoint
 */
@Slf4j
@Service
public class WhatsAppFlowsCryptoService {

    private static final int GCM_TAG_LENGTH_BITS = 128;
    private static final int GCM_TAG_LENGTH_BYTES = 16;
    private static final String RSA_ALGORITHM = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding";
    private static final String AES_ALGORITHM = "AES/GCM/NoPadding";

    private final PrivateKey privateKey;

    public WhatsAppFlowsCryptoService(WhatsAppFlowsConfig config) {
        this.privateKey = loadPrivateKey(config.getPrivateKey());
    }

    /**
     * Resultado da decifração — contém o JSON decifrado e os materiais criptográficos
     * necessários para cifrar a resposta.
     */
    public record DecryptionResult(String json, byte[] aesKey, byte[] initialVector) {}

    /**
     * Decifra um request recebido da Meta no exchange endpoint.
     *
     * @param encryptedAesKey   chave AES cifrada com RSA (base64)
     * @param encryptedFlowData payload cifrado com AES-GCM (base64, últimos 16 bytes = auth tag)
     * @param initialVector     IV do AES-GCM (base64)
     */
    public DecryptionResult decrypt(String encryptedAesKey, String encryptedFlowData, String initialVector) {
        if (privateKey == null) {
            throw new WhatsAppFlowsCryptoException("Chave privada RSA não configurada", null);
        }
        try {
            byte[] aesKey = decryptAesKey(Base64.getDecoder().decode(encryptedAesKey));
            byte[] iv = Base64.getDecoder().decode(initialVector);
            byte[] encryptedData = Base64.getDecoder().decode(encryptedFlowData);
            String json = decryptAesGcm(encryptedData, aesKey, iv);
            return new DecryptionResult(json, aesKey, iv);
        } catch (Exception e) {
            log.error("Falha ao decifrar payload do WhatsApp Flows: {}", e.getMessage());
            throw new WhatsAppFlowsCryptoException("Falha ao decifrar payload do Flow", e);
        }
    }

    /**
     * Cifra a resposta a ser enviada de volta para a Meta.
     * O IV é invertido bit a bit (XOR 0xFF) antes de cifrar, conforme especificação da Meta.
     *
     * @param responseJson  JSON de resposta (próxima tela ou screen: SUCCESS)
     * @param aesKey        chave AES obtida na decifração do request
     * @param initialVector IV original obtido na decifração do request
     * @return payload cifrado em base64 (ciphertext + auth tag de 16 bytes)
     */
    public String encrypt(String responseJson, byte[] aesKey, byte[] initialVector) {
        try {
            byte[] flippedIv = flipIv(initialVector);
            byte[] plaintext = responseJson.getBytes(StandardCharsets.UTF_8);

            Cipher cipher = Cipher.getInstance(AES_ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(aesKey, "AES"),
                    new GCMParameterSpec(GCM_TAG_LENGTH_BITS, flippedIv));

            // Java AES/GCM produz ciphertext + auth tag concatenados
            byte[] encrypted = cipher.doFinal(plaintext);
            return Base64.getEncoder().encodeToString(encrypted);
        } catch (Exception e) {
            log.error("Falha ao cifrar resposta do WhatsApp Flows: {}", e.getMessage());
            throw new WhatsAppFlowsCryptoException("Falha ao cifrar resposta do Flow", e);
        }
    }

    // --- private helpers ---

    private byte[] decryptAesKey(byte[] encryptedAesKey) throws Exception {
        Cipher rsaCipher = Cipher.getInstance(RSA_ALGORITHM);
        OAEPParameterSpec oaepParams = new OAEPParameterSpec(
                "SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT);
        rsaCipher.init(Cipher.DECRYPT_MODE, privateKey, oaepParams);
        return rsaCipher.doFinal(encryptedAesKey);
    }

    private String decryptAesGcm(byte[] encryptedData, byte[] aesKey, byte[] iv) throws Exception {
        // encryptedData = ciphertext + auth tag (últimos 16 bytes)
        Cipher cipher = Cipher.getInstance(AES_ALGORITHM);
        cipher.init(Cipher.DECRYPT_MODE,
                new SecretKeySpec(aesKey, "AES"),
                new GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv));

        // Java AES/GCM espera ciphertext+tag concatenados — decifra e verifica a autenticidade automaticamente
        int ciphertextLength = encryptedData.length - GCM_TAG_LENGTH_BYTES;
        cipher.update(encryptedData, 0, ciphertextLength);
        cipher.update(encryptedData, ciphertextLength, GCM_TAG_LENGTH_BYTES);
        byte[] decrypted = cipher.doFinal();
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    /** Inverte todos os bits do IV (XOR 0xFF) — requisito da Meta para a resposta. */
    private byte[] flipIv(byte[] iv) {
        byte[] flipped = new byte[iv.length];
        for (int i = 0; i < iv.length; i++) {
            flipped[i] = (byte) (iv[i] ^ 0xFF);
        }
        return flipped;
    }

    private PrivateKey loadPrivateKey(String base64PrivateKey) {
        if (base64PrivateKey == null || base64PrivateKey.isBlank()) {
            log.warn("WHATSAPP_FLOWS_RSA_PRIVATE_KEY não configurada — exchange endpoint inoperante");
            return null;
        }
        try {
            byte[] keyBytes = Base64.getDecoder().decode(base64PrivateKey.strip());
            return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(keyBytes));
        } catch (Exception e) {
            log.error("Falha ao carregar chave privada RSA do WhatsApp Flows: {}", e.getMessage());
            throw new IllegalStateException("Chave privada RSA inválida para WhatsApp Flows", e);
        }
    }

    public static class WhatsAppFlowsCryptoException extends RuntimeException {
        public WhatsAppFlowsCryptoException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
