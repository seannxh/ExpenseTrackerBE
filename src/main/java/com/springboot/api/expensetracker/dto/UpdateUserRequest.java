package com.springboot.api.expensetracker.dto;

import lombok.Getter;
import lombok.Setter;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@Getter
@Setter
public class UpdateUserRequest {
    @Size(min = 2, max = 100, message = "Name must be 2-100 characters")
    private String name;

    // New password (optional). Changing it requires currentPassword; prefer POST /auth/change-password.
    @Size(max = 72, message = "Password is too long")
    private String password;

    @Size(max = 200, message = "Password is too long")
    private String currentPassword;

    // Optional. 0 or null clears it. Absent from the JSON means "leave unchanged" (see monthlyTakeHomeProvided).
    @DecimalMin(value = "0", message = "Monthly take-home must be between 0 and 10,000,000")
    @DecimalMax(value = "10000000", message = "Monthly take-home must be between 0 and 10,000,000")
    @Digits(integer = 8, fraction = 2, message = "Monthly take-home can have at most 2 decimal places")
    private BigDecimal monthlyTakeHome;

    @JsonIgnore
    private boolean monthlyTakeHomeProvided;

    // Optional. Absent leaves it as it is.
    private Boolean subscriptionAlerts;

    // Optional. Absent leaves it as it is.
    @Pattern(regexp = "light|dark", message = "Theme must be light or dark")
    private String theme;

    // Jackson only calls this when the key is present, so explicit null can be told apart from absent.
    public void setMonthlyTakeHome(BigDecimal value) {
        this.monthlyTakeHome = value;
        this.monthlyTakeHomeProvided = true;
    }

    // Accepted for backward compatibility but ignored: the email is the account identity.
    private String email;
}
