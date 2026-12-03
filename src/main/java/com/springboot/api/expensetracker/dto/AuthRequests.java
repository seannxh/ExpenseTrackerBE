package com.springboot.api.expensetracker.dto;

import javax.validation.constraints.NotBlank;
import javax.validation.constraints.Size;

/** Request bodies for the auth endpoints that are not covered by the legacy model classes. */
public final class AuthRequests {

    private AuthRequests() {
    }

    public record Refresh(@NotBlank(message = "refreshToken is required") String refreshToken) {
    }

    /** Both fields optional: revoke the given refresh token, and/or every session when allDevices is true. */
    public record Logout(String refreshToken, Boolean allDevices) {
    }

    public record ChangePassword(
            @NotBlank(message = "Current password is required") @Size(max = 200) String currentPassword,
            @NotBlank(message = "New password is required") @StrongPassword String newPassword) {
    }

    public record ForgotPassword(
            @NotBlank(message = "Email is required") @Size(max = 254, message = "Email is too long") String email) {
    }

    public record ResetPassword(
            @NotBlank(message = "Token is required") @Size(max = 200) String token,
            @NotBlank(message = "New password is required") @StrongPassword String newPassword) {
    }
}
