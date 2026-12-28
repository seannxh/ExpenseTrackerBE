package com.springboot.api.expensetracker.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request bodies for the auth endpoints that are not covered by the legacy model classes. */
public final class AuthRequests {

    private AuthRequests() {
    }

    /** The refresh token normally comes from its cookie; the body field is for clients that can't keep cookies. */
    public record Refresh(String refreshToken) {
    }

    /** The one-time code from the Google sign-in redirect. */
    public record OAuthExchange(String code) {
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
