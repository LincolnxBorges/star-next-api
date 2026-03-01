package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.*;

@Documented
@Constraint(validatedBy = CEPValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER})
@Retention(RetentionPolicy.RUNTIME)
public @interface CEP {
    String message() default "Invalid CEP";
    Class<?>[] groups() default {};
    Class<? extends Payload>[] payload() default {};
}
