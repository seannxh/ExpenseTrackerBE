package com.springboot.api.expensetracker.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import jakarta.validation.constraints.Pattern;
import java.lang.annotation.*;

/** 8-72 characters (72 is the BCrypt input limit) with at least one digit and one uppercase letter. */
@Documented
@Constraint(validatedBy = {})
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
@Pattern(regexp = StrongPassword.REGEX, message = StrongPassword.MESSAGE)
public @interface StrongPassword {
    String REGEX = "^(?=.*\\d)(?=.*[A-Z]).{8,72}$";
    String MESSAGE = "Password must be 8-72 characters and contain a number and an uppercase letter";

    String message() default MESSAGE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
