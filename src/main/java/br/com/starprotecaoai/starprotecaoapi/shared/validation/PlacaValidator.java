package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.regex.Pattern;

public class PlacaValidator implements ConstraintValidator<Placa, String> {

    private static final Pattern PLACA_PATTERN = Pattern.compile(
            "^[A-Z]{3}\\d{4}$|^[A-Z]{3}\\d[A-Z]\\d{2}$"
    );

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String normalized = value.toUpperCase().replace("-", "");
        return PLACA_PATTERN.matcher(normalized).matches();
    }
}
