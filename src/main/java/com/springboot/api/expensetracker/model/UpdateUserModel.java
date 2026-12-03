package com.springboot.api.expensetracker.model;

import lombok.Getter;
import lombok.Setter;

import javax.validation.constraints.Size;

@Getter
@Setter
public class UpdateUserModel {
    @Size(min = 2, max = 100, message = "Name must be 2-100 characters")
    private String name;

    // New password (optional). Changing it requires currentPassword; prefer POST /auth/change-password.
    @Size(max = 72, message = "Password is too long")
    private String password;

    @Size(max = 200, message = "Password is too long")
    private String currentPassword;

    // Accepted for backward compatibility but ignored: the email is the account identity.
    private String email;
}
