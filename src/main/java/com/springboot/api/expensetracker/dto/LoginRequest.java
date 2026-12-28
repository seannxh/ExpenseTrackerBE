package com.springboot.api.expensetracker.dto;

import lombok.Getter;
import lombok.Setter;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Setter
@Getter
public class LoginRequest {
    @NotBlank(message = "Email is required")
    @Size(max = 254, message = "Email is too long")
    private String email;

    @NotBlank(message = "Password is required")
    @Size(max = 200, message = "Password is too long")
    private String password;

    // Pasted emails often carry stray whitespace; trim before validation runs.
    public void setEmail(String email) {
        this.email = email == null ? null : email.trim();
    }
}
