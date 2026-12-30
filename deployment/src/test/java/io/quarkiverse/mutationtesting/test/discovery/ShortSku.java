package io.quarkiverse.mutationtesting.test.discovery;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Size;

@Sku
@Size(max = 8)
@Constraint(validatedBy = {})
@Target({ ElementType.FIELD, ElementType.PARAMETER })
@Retention(RetentionPolicy.RUNTIME)
public @interface ShortSku {

    String message() default "is not a short stock keeping unit";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
