package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.*;

@Documented
@Constraint(validatedBy = UFValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface UF {
    String message() default "Invalid state (UF)";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
