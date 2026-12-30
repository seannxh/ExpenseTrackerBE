package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.PasswordResetToken;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.PasswordResetTokenRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.SessionService;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;

/** Forgot / reset password flow with expiring, single-use tokens (only hashes are persisted). */
@Service
public class PasswordResetService implements DisposableBean {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);

    /** How far back the per-account limit looks, and so how long used and expired tokens are kept. */
    private static final Duration LIMIT_WINDOW = Duration.ofHours(1);

    private record Mail(Long userId, String to, String subject, BrandedEmail.Rendered email) {
    }

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final SessionService sessions;
    private final PasswordEncoder passwordEncoder;
    private final EmailSender emailSender;
    private final TransactionTemplate transaction;
    private final String frontendUrl;
    private final String resetPath;
    private final Duration ttl;
    private final int maxPerHour;
    /** One request at a time, so the per-account count is exact. Not a bean: Spring Boot would drop its own executor. */
    private final ThreadPoolTaskExecutor background = new ThreadPoolTaskExecutor();

    public PasswordResetService(UserRepository userRepository,
                                PasswordResetTokenRepository tokenRepository,
                                SessionService sessions,
                                PasswordEncoder passwordEncoder,
                                EmailSender emailSender,
                                PlatformTransactionManager transactionManager,
                                @Value("${app.frontend.url}") String frontendUrl,
                                @Value("${app.frontend.reset-password-path:/reset-password}") String resetPath,
                                @Value("${app.security.reset-token-minutes:30}") long ttlMinutes,
                                @Value("${app.security.reset-emails-per-hour:3}") int maxPerHour) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.sessions = sessions;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.transaction = new TransactionTemplate(transactionManager);
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.resetPath = resetPath;
        this.ttl = Duration.ofMinutes(ttlMinutes);
        this.maxPerHour = maxPerHour;
        background.setThreadNamePrefix("password-reset-");
        background.setCorePoolSize(1);
        background.setMaxPoolSize(1);
        background.setQueueCapacity(200);
        background.setWaitForTasksToCompleteOnShutdown(true); // a deploy shouldn't lose an email
        background.setAwaitTerminationSeconds(20);
        background.initialize();
    }

    /**
     * Returns right away and does everything in the background, so neither the answer nor how long it takes tells
     * callers whether the email is registered.
     */
    public void requestReset(String rawEmail) {
        String email = TokenHasher.normalizeEmail(rawEmail);
        try {
            background.execute(() -> prepareAndSend(email));
        } catch (TaskRejectedException e) {
            log.error("Too many password reset requests waiting, one was dropped");
        }
    }

    private void prepareAndSend(String email) {
        Long userId = null;
        try {
            Mail mail = transaction.execute(status -> prepare(email));
            if (mail != null) {
                userId = mail.userId();
                emailSender.send(mail.to(), mail.subject(), mail.email());
            }
        } catch (RuntimeException e) {
            log.error("Failed to send password reset email for user id={}", userId, e);
        }
    }

    /** Saves a new token and writes its email. Null when there is nobody to email, or they have had enough. */
    private Mail prepare(String email) {
        UserModel user = userRepository.findByEmailIgnoreCase(email).orElse(null);
        Instant now = Instant.now();
        if (user == null) {
            return null;
        }
        if (tokenRepository.countByUserIdAndCreatedAtAfter(user.getId(), now.minus(LIMIT_WINDOW)) >= maxPerHour) {
            log.info("Password reset limit reached for user id={}", user.getId());
            return null; // the last link they were sent still works
        }

        tokenRepository.invalidateAllForUser(user.getId());
        tokenRepository.deleteExpired(now.minus(LIMIT_WINDOW));

        // Google-only accounts have no password to reset. Their record is born used: it only counts toward the limit.
        boolean googleOnly = user.isOauthUser() && user.getPassword() == null;
        String token = TokenHasher.randomToken();
        PasswordResetToken record = new PasswordResetToken();
        record.setTokenHash(TokenHasher.sha256(token));
        record.setUserId(user.getId());
        record.setExpiresAt(now.plus(ttl));
        record.setUsed(googleOnly);
        tokenRepository.save(record);

        return googleOnly
                ? new Mail(user.getId(), user.getEmail(), "You sign in to Ledgerly with Google", googleEmail(user))
                : new Mail(user.getId(), user.getEmail(), "Reset your Ledgerly password", resetEmail(user, token));
    }

    private BrandedEmail.Rendered resetEmail(UserModel user, String token) {
        return BrandedEmail.builder()
                .preheader("This link works once, for " + ttl.toMinutes() + " minutes.")
                .heading("Choose a new password")
                .paragraph(greeting(user))
                .paragraph("Someone asked to reset the password for your Ledgerly account. If that was you, use the "
                        + "button below. It works once, for the next " + ttl.toMinutes() + " minutes.")
                .button("Choose a new password", frontendUrl + resetPath + "?token=" + token)
                .footer("If you didn’t ask for this, you can ignore this email. Your password stays the same.")
                .build();
    }

    private BrandedEmail.Rendered googleEmail(UserModel user) {
        return BrandedEmail.builder()
                .preheader("Your account has no password to reset.")
                .heading("You sign in with Google")
                .paragraph(greeting(user))
                .paragraph("Someone asked to reset the password for your Ledgerly account. It doesn’t have one, because "
                        + "you sign in with Google. Choose “Continue with Google” on the sign-in page.")
                .button("Go to sign in", frontendUrl + "/login")
                .footer("If you didn’t ask for this, you can ignore this email. Nothing has changed.")
                .build();
    }

    private static String greeting(UserModel user) {
        String name = user.getName();
        return "Hi " + (name == null || name.isBlank() ? "there" : name.trim().split("\\s+")[0]) + ",";
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        String invalid = "This reset link is invalid or has expired";
        String hash = TokenHasher.sha256(token);
        // Marked used in one step, so two requests with the same link can't both get through.
        if (tokenRepository.use(hash, Instant.now()) == 0) {
            throw ApiException.badRequest(invalid);
        }
        UserModel user = tokenRepository.findByTokenHash(hash)
                .flatMap(t -> userRepository.findById(t.getUserId()))
                .orElseThrow(() -> ApiException.badRequest(invalid));

        user.setPassword(passwordEncoder.encode(newPassword));
        user.setFailedLoginAttempts(0);
        user.setLockedUntil(null);
        user.setEmailVerified(true); // the link was only sent to this address
        userRepository.save(user);

        // A reset usually means someone else may know the old password, so every session ends.
        sessions.endAllFor(user.getId());
    }

    @Override
    public void destroy() {
        background.shutdown();
    }
}
