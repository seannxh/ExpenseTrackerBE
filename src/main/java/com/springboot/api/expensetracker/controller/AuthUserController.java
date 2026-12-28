package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.AuthRequests;
import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.dto.LoginRequest;
import com.springboot.api.expensetracker.dto.SignupRequest;
import com.springboot.api.expensetracker.dto.UpdateUserRequest;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.security.AuthCookies;
import com.springboot.api.expensetracker.security.JwtUtils;
import com.springboot.api.expensetracker.security.OAuthLoginCodes;
import com.springboot.api.expensetracker.service.AuthService;
import com.springboot.api.expensetracker.service.PasswordResetService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.validation.Valid;
import java.util.Map;

/**
 * Sign-in endpoints. Tokens travel only in HttpOnly cookies (see {@link AuthCookies}); response bodies say who
 * signed in, never the tokens themselves, so a script on the page has nothing to steal.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthUserController {

    private final AuthService authService;
    private final PasswordResetService passwordResetService;
    private final AuthCookies cookies;
    private final OAuthLoginCodes oauthCodes;
    private final JwtUtils jwtUtils;

    public AuthUserController(AuthService authService, PasswordResetService passwordResetService,
                              AuthCookies cookies, OAuthLoginCodes oauthCodes, JwtUtils jwtUtils) {
        this.authService = authService;
        this.passwordResetService = passwordResetService;
        this.cookies = cookies;
        this.oauthCodes = oauthCodes;
        this.jwtUtils = jwtUtils;
    }

    @PostMapping("/signup")
    public Map<String, String> signup(@Valid @RequestBody SignupRequest request, HttpServletResponse response) {
        return signedIn(authService.signup(request), response);
    }

    @PostMapping("/login")
    public Map<String, String> login(@Valid @RequestBody LoginRequest request, HttpServletResponse response) {
        return signedIn(authService.login(request), response);
    }

    /** Trades the one-time code from the Google sign-in redirect for session cookies. */
    @PostMapping("/oauth/exchange")
    public Map<String, String> exchangeOAuthCode(@RequestBody AuthRequests.OAuthExchange body,
                                                 HttpServletResponse response) {
        String email = oauthCodes.redeem(body == null ? null : body.code());
        if (email == null) {
            throw ApiException.unauthorized("That sign-in link has expired. Please sign in again.");
        }
        return signedIn(authService.issueTokensForEmail(email), response);
    }

    /** Uses the refresh cookie (or, for non-browser clients, a refreshToken in the body) to get a new access token. */
    @PostMapping("/refresh")
    public Map<String, String> refresh(@RequestBody(required = false) AuthRequests.Refresh body,
                                       HttpServletRequest request, HttpServletResponse response) {
        String refresh = refreshTokenFrom(request, body == null ? null : body.refreshToken());
        if (refresh == null) {
            throw ApiException.unauthorized("Invalid or expired refresh token");
        }
        return signedIn(authService.refreshToken(refresh), response);
    }

    /** Public: holding the refresh token is proof enough to revoke it. allDevices needs a valid access token too. */
    @PostMapping("/logout")
    public Map<String, String> logout(@RequestBody(required = false) AuthRequests.Logout body, Authentication auth,
                                      HttpServletRequest request, HttpServletResponse response) {
        String refresh = refreshTokenFrom(request, body == null ? null : body.refreshToken());
        boolean all = body != null && Boolean.TRUE.equals(body.allDevices());
        authService.logout(refresh, all, auth == null ? null : auth.getName());
        cookies.clear(response);
        return Map.of("message", "Logged out");
    }

    /** Hands the browser a CSRF token (in the readable XSRF-TOKEN cookie) before its first change request. */
    @GetMapping("/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        return Map.of("headerName", token.getHeaderName());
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
                                              Authentication auth, HttpServletResponse response) {
        authService.changePassword(auth.getName(), body.currentPassword(), body.newPassword());
        cookies.clear(response);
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
    public ResponseEntity<?> deleteUser(Authentication auth, HttpServletResponse response) {
        authService.deleteUser(auth.getName());
        cookies.clear(response);
        return ResponseEntity.ok("User deleted");
    }

    /** Puts fresh tokens in cookies and tells the client who is signed in. */
    private Map<String, String> signedIn(Map<String, String> tokens, HttpServletResponse response) {
        String access = tokens.get("accessToken");
        cookies.writeAccess(response, access);
        cookies.writeRefresh(response, tokens.get("refreshToken"));
        return Map.of("email", jwtUtils.parseSubject(access, JwtUtils.ACCESS));
    }

    private static String refreshTokenFrom(HttpServletRequest request, String fromBody) {
        String fromCookie = AuthCookies.read(request, AuthCookies.REFRESH_COOKIE);
        return fromCookie != null ? fromCookie : (fromBody == null || fromBody.isBlank() ? null : fromBody);
    }
}
