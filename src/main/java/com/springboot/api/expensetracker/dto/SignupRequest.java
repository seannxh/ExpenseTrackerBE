package com.springboot.api.expensetracker.dto;

import com.springboot.api.expensetracker.dto.StrongPassword;
import lombok.Getter;
import lombok.Setter;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@Setter
@Getter
public class SignupRequest {
    @NotBlank(message = "Email is required")
    @Email(message = "Invalid email format")
    @Pattern(regexp = ".+@.+\\..{2,}", message = "Invalid email format")
    @Size(max = 254, message = "Email is too long")
    private String email;

    @NotBlank(message = "Name cannot be empty")
    @Size(min = 2, max = 100, message = "Name must be 2-100 characters")
    private String name;

    @NotBlank(message = "Password is required")
    @StrongPassword
    private String password;

    // Pasted emails often carry stray whitespace; trim before validation runs.
    public void setEmail(String email) {
        this.email = email == null ? null : email.trim();
    }
}
