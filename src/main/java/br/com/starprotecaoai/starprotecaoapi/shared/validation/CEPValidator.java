package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.digitsOnly;

public class CEPValidator implements ConstraintValidator<CEP, String> {

    @Override
    public boolean isValid(String value, ConstraintValidatorContext context) {
        if (value == null || value.isBlank()) {
            return true;
        }
        return digitsOnly(value).length() == 8;
    }
}
