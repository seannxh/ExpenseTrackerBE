package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.AuthRequests;
import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.dto.LoginRequest;
import com.springboot.api.expensetracker.dto.SignupRequest;
import com.springboot.api.expensetracker.dto.UpdateUserRequest;
import com.springboot.api.expensetracker.service.AuthService;
import com.springboot.api.expensetracker.service.PasswordResetService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthUserController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;

    public AuthUserController(AuthService authService, PasswordResetService passwordResetService) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
    }

    @PostMapping("/signup")
    public Map<String, String> signup(@Valid @RequestBody SignupRequest request) {
        return authService.signup(request);
    }

    @PostMapping("/login")
    public Map<String, String> login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    @PostMapping("/refresh")
    public Map<String, String> refresh(@Valid @RequestBody AuthRequests.Refresh body) {
        return authService.refreshToken(body.refreshToken());
    }

    /** Public: holding the refresh token is proof enough to revoke it. allDevices needs a valid access token too. */
    @PostMapping("/logout")
    public Map<String, String> logout(@RequestBody(required = false) AuthRequests.Logout body, Authentication auth) {
        String refresh = body == null ? null : body.refreshToken();
        boolean all = body != null && Boolean.TRUE.equals(body.allDevices());
        authService.logout(refresh, all, auth == null ? null : auth.getName());
        return Map.of("message", "Logged out");
    }

    @GetMapping("/me")
    public UserProfile me(Authentication auth) {
        return authService.me(auth.getName());
    }

    @PutMapping("/update")
    public ResponseEntity<?> updateUser(@Valid @RequestBody UpdateUserRequest request, Authentication auth) {
        authService.updateUser(request, auth.getName());
        return ResponseEntity.ok(Map.of("message", "User updated successfully"));
    }

    @PostMapping("/change-password")
    public Map<String, String> changePassword(@Valid @RequestBody AuthRequests.ChangePassword body,
                                              Authentication auth) {
        authService.changePassword(auth.getName(), body.currentPassword(), body.newPassword());
        return Map.of("message", "Password changed. Please sign in again with your new password.");
    }

    @PostMapping("/forgot-password")
    public Map<String, String> forgotPassword(@Valid @RequestBody AuthRequests.ForgotPassword body) {
        passwordResetService.requestReset(body.email());
        return Map.of("message", "If that email is registered, a reset link has been sent.");
    }

    @PostMapping("/reset-password")
    public Map<String, String> resetPassword(@Valid @RequestBody AuthRequests.ResetPassword body) {
        passwordResetService.resetPassword(body.token(), body.newPassword());
        return Map.of("message", "Password has been reset. You can now sign in.");
    }

    @DeleteMapping("/delete")
    public ResponseEntity<?> deleteUser(Authentication auth) {
        authService.deleteUser(auth.getName());
        return ResponseEntity.ok("User deleted");
    }
}
