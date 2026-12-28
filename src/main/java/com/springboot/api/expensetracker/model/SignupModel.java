package com.springboot.api.expensetracker.model;

import com.springboot.api.expensetracker.dto.StrongPassword;
import lombok.Getter;
import lombok.Setter;

import javax.validation.constraints.Email;
import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Pattern;
import javax.validation.constraints.Size;

@Setter
@Getter
public class SignupModel {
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
