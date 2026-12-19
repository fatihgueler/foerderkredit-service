package de.gueler.foerderkredit.iban;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Der Wert muss eine formal gültige IBAN sein (Aufbau und Prüfziffer). {@code null} ist erlaubt. */
@Documented
@Constraint(validatedBy = GueltigeIban.Pruefer.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface GueltigeIban {

    String message() default "Die IBAN ist ungültig (Aufbau oder Prüfziffer).";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Pruefer implements ConstraintValidator<GueltigeIban, String> {
        @Override
        public boolean isValid(String wert, ConstraintValidatorContext context) {
            return wert == null || IbanSchutz.istGueltig(wert);
        }
    }
}
