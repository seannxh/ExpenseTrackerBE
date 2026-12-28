package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.PasswordResetToken;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.PasswordResetTokenRepository;
import com.springboot.api.expensetracker.repository.RefreshTokenRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;

/** Forgot / reset password flow with expiring, single-use tokens (only hashes are persisted). */
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailSender emailSender;
    private final String frontendUrl;
    private final String resetPath;
    private final Duration ttl;

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                RefreshTokenRepository refreshTokenRepository,
                                PasswordEncoder passwordEncoder,
                                EmailSender emailSender,
                                @Value("${app.frontend.url}") String frontendUrl,
                                @Value("${app.frontend.reset-password-path:/reset-password}") String resetPath,
                                @Value("${app.security.reset-token-minutes:30}") long ttlMinutes) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.refreshTokenRepository = refreshTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.resetPath = resetPath;
        this.ttl = Duration.ofMinutes(ttlMinutes);
    }

    /** Always completes silently so callers cannot tell whether the email is registered. */
    @Transactional
    public void requestReset(String rawEmail) {
        String email = TokenHasher.normalizeEmail(rawEmail);
        UserModel user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            return;
        }

        tokenRepository.invalidateAllForUser(user.getId());
        tokenRepository.deleteExpired(Instant.now());

        String token = TokenHasher.randomToken();
        PasswordResetToken record = new PasswordResetToken();
        record.setTokenHash(TokenHasher.sha256(token));
        record.setUserId(user.getId());
        record.setExpiresAt(Instant.now().plus(ttl));
        tokenRepository.save(record);

        String link = frontendUrl + resetPath + "?token=" + token;
        String body = "Hi " + user.getName() + ",\n\n"
                + "Use the link below to reset your ExpenseTracker password. It expires in "
                + ttl.toMinutes() + " minutes and can be used once.\n\n"
                + link + "\n\n"
                + "If you did not request this, you can ignore this email.";
        try {
            emailSender.send(user.getEmail(), "Reset your ExpenseTracker password", body);
        } catch (Exception e) {
            // Do not surface delivery problems: it would reveal that the account exists.
            log.error("Failed to send password reset email for user id={}", user.getId(), e);
        }
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        String invalid = "This reset link is invalid or has expired";
        PasswordResetToken record = tokenRepository.findByTokenHash(TokenHasher.sha256(token))
                .filter(t -> !t.isUsed() && t.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.badRequest(invalid));

        UserModel user = userRepository.findById(record.getUserId())
                .orElseThrow(() -> ApiException.badRequest(invalid));

        record.setUsed(true);
        tokenRepository.save(record);

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setEmailVerified(true); // the link was only sent to this address
        user.revokeAccessTokens();
        userRepository.save(user);

        refreshTokenRepository.revokeAllForUser(user.getId());
    }
}
