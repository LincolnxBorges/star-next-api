package br.com.starprotecaoai.starprotecaoapi.shared.security;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Converter JPA que cifra o valor ao gravar e decifra ao ler, via {@link EncryptionService}.
 * É um bean Spring (o Hibernate o resolve pelo SpringBeanContainer), então recebe o serviço por injeção.
 *
 * <p>Valores cifrados carregam o prefixo {@value #PREFIX}. Na leitura, valores <b>sem</b> o prefixo são
 * tratados como texto claro legado e devolvidos como estão — assim dados pré-existentes continuam legíveis
 * e passam a ser cifrados no próximo save, sem precisar de migração de dados.
 */
@Component
@Converter
@RequiredArgsConstructor
public class EncryptedStringConverter implements AttributeConverter<String, String> {

    static final String PREFIX = "enc:";

    private final EncryptionService encryptionService;

    @Override
    public String convertToDatabaseColumn(String attribute) {
        if (attribute == null || attribute.isBlank()) {
            return attribute;
        }
        return PREFIX + encryptionService.encrypt(attribute);
    }

    @Override
    public String convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return dbData;
        }
        if (!dbData.startsWith(PREFIX)) {
            return dbData; // texto claro legado — sem migração de dados
        }
        return encryptionService.decrypt(dbData.substring(PREFIX.length()));
    }
}
