package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.bank.BankService;
import com.springboot.api.expensetracker.community.DealService;
import com.springboot.api.expensetracker.repository.BudgetRepository;
import com.springboot.api.expensetracker.dto.StrongPassword;
import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.dto.LoginRequest;
import com.springboot.api.expensetracker.model.RefreshToken;
import com.springboot.api.expensetracker.dto.SignupRequest;
import com.springboot.api.expensetracker.dto.UpdateUserRequest;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.PasswordResetTokenRepository;
import com.springboot.api.expensetracker.repository.RefreshTokenRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.JwtUtils;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class AuthServiceImplement implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImplement.class);
    private static final String BAD_CREDENTIALS = "Invalid email or password";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordResetTokenRepository resetTokenRepository;
    private final ExpenseRepository expenseRepository;
    private final BudgetRepository budgetRepository;
    private final BankService bankService;
    private final DealService dealService;

    private final int maxFailedLogins;
    private final Duration lockoutDuration;

    // Compared against when the email is unknown so response time does not reveal which emails exist.
    private final String dummyHash;

    public AuthServiceImplement(UserRepository userRepository,
                                PasswordEncoder passwordEncoder,
                                JwtUtils jwtUtils,
                                RefreshTokenRepository refreshTokenRepository,
                                PasswordResetTokenRepository resetTokenRepository,
                                ExpenseRepository expenseRepository,
                                BudgetRepository budgetRepository,
                                BankService bankService,
                                DealService dealService,
                                @Value("${app.security.max-failed-logins:5}") int maxFailedLogins,
                                @Value("${app.security.lockout-minutes:15}") long lockoutMinutes) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.refreshTokenRepository = refreshTokenRepository;
        this.resetTokenRepository = resetTokenRepository;
        this.expenseRepository = expenseRepository;
        this.budgetRepository = budgetRepository;
        this.bankService = bankService;
        this.dealService = dealService;
        this.maxFailedLogins = maxFailedLogins;
        this.lockoutDuration = Duration.ofMinutes(lockoutMinutes);
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    @Override
    @Transactional
    public Map<String, String> signup(SignupRequest request) {
        String email = TokenHasher.normalizeEmail(request.getEmail());
        if (userRepository.findByEmailIgnoreCase(email).isPresent()) {
            throw ApiException.conflict("Email is already registered");
        }

        UserModel newUser = new UserModel();
        newUser.setEmail(email);
        newUser.setName(request.getName().trim());
        newUser.setPassword(passwordEncoder.encode(request.getPassword()));
        newUser.setCreatedAt(Instant.now());
        try {
            userRepository.saveAndFlush(newUser);
        } catch (DataIntegrityViolationException e) {
            throw ApiException.conflict("Email is already registered");
        }
        return issueTokens(newUser);
    }

    @Override
    @Transactional(noRollbackFor = ApiException.class)
    public Map<String, String> login(LoginRequest request) {
        String email = TokenHasher.normalizeEmail(request.getEmail());
        UserModel user = userRepository.findByEmailIgnoreCase(email).orElse(null);

        if (user == null) {
            passwordEncoder.matches(request.getPassword(), dummyHash);
            throw ApiException.unauthorized(BAD_CREDENTIALS);
        }

        Instant now = Instant.now();
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(now)) {
            long minutes = Math.max(1, Duration.between(now, user.getLockedUntil()).toMinutes() + 1);
            throw ApiException.tooManyRequests(
                    "Too many failed attempts. Try again in about " + minutes + " minute(s).");
        }

        boolean ok = user.getPassword() != null && passwordEncoder.matches(request.getPassword(), user.getPassword());
        if (!ok) {
            registerFailure(user, now);
            throw ApiException.unauthorized(BAD_CREDENTIALS);
        }

        if (user.failedAttempts() > 0 || user.getLockedUntil() != null) {
            user.setFailedLoginAttempts(0);
            user.setLockedUntil(null);
            userRepository.save(user);
        }
        return issueTokens(user);
    }

    private void registerFailure(UserModel user, Instant now) {
        int attempts = user.failedAttempts() + 1;
        if (attempts >= maxFailedLogins) {
            user.setLockedUntil(now.plus(lockoutDuration));
            user.setFailedLoginAttempts(0);
            log.warn("Account id={} locked after repeated failed logins", user.getId());
        } else {
            user.setFailedLoginAttempts(attempts);
        }
        userRepository.save(user);
    }

    @Override
    @Transactional
    public Map<String, String> issueTokens(UserModel user) {
        String access = jwtUtils.generateToken(user.getEmail(), user.tokenVersionOrZero());
        String refresh = jwtUtils.generateRefreshToken(user.getEmail());

        RefreshToken record = new RefreshToken();
        record.setTokenHash(TokenHasher.sha256(refresh));
        record.setUserId(user.getId());
        record.setExpiresAt(Instant.now().plus(jwtUtils.getRefreshTtl()));
        refreshTokenRepository.save(record);

        return tokenResponse(access, refresh);
    }

    @Override
    @Transactional
    public Map<String, String> refreshToken(String refreshToken) {
        String invalid = "Invalid or expired refresh token";
        String email;
        try {
            email = jwtUtils.parseSubject(refreshToken, JwtUtils.REFRESH);
        } catch (Exception e) {
            throw ApiException.unauthorized(invalid);
        }

        RefreshToken stored = refreshTokenRepository.findByTokenHash(TokenHasher.sha256(refreshToken))
                .filter(t -> !t.isRevoked() && t.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(() -> ApiException.unauthorized(invalid));

        UserModel user = userRepository.findByEmailIgnoreCase(email)
                .filter(u -> u.getId().equals(stored.getUserId()))
                .orElseThrow(() -> ApiException.unauthorized(invalid));

        // The refresh token is not rotated: the current frontend keeps using the one it already has.
        String access = jwtUtils.generateToken(user.getEmail(), user.tokenVersionOrZero());
        return tokenResponse(access, refreshToken);
    }

    /** "token" is what the current frontend reads; "accessToken" is the same value for newer clients. */
    private static Map<String, String> tokenResponse(String access, String refresh) {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("token", access);
        tokens.put("accessToken", access);
        tokens.put("refreshToken", refresh);
        return tokens;
    }

    @Override
    @Transactional
    public void logout(String refreshToken, boolean allDevices, String authenticatedEmail) {
        if (refreshToken != null && !refreshToken.isBlank()) {
            refreshTokenRepository.findByTokenHash(TokenHasher.sha256(refreshToken)).ifPresent(t -> {
                if (allDevices) {
                    refreshTokenRepository.revokeAllForUser(t.getUserId());
                } else {
                    t.setRevoked(true);
                    refreshTokenRepository.save(t);
                }
            });
        }
        if (allDevices && authenticatedEmail != null) {
            userRepository.findByEmailIgnoreCase(authenticatedEmail)
                    .ifPresent(u -> refreshTokenRepository.revokeAllForUser(u.getId()));
        }
    }

    @Override
    public UserProfile me(String email) {
        return UserProfile.from(requireUser(email));
    }

    @Override
    @Transactional
    public UserModel updateUser(UpdateUserRequest request, String email) {
        UserModel user = requireUser(email);

        if (request.getName() != null && !request.getName().isBlank()) {
            user.setName(request.getName().trim());
        }

        if (request.isMonthlyTakeHomeProvided()) {
            BigDecimal v = request.getMonthlyTakeHome();
            user.setMonthlyTakeHome(v == null || v.signum() == 0 ? null : v.setScale(2, RoundingMode.UNNECESSARY));
        }

        if (request.getSubscriptionAlerts() != null) {
            user.setSubscriptionAlerts(request.getSubscriptionAlerts());
        }

        if (request.getPassword() != null && !request.getPassword().isBlank()) {
            if (request.getCurrentPassword() == null || request.getCurrentPassword().isBlank()) {
                throw ApiException.badRequest(
                        "Changing the password requires currentPassword (or use POST /auth/change-password)");
            }
            applyPasswordChange(user, request.getCurrentPassword(), request.getPassword());
        }
        return userRepository.save(user);
    }

    @Override
    @Transactional
    public void changePassword(String email, String currentPassword, String newPassword) {
        applyPasswordChange(requireUser(email), currentPassword, newPassword);
    }

    private void applyPasswordChange(UserModel user, String currentPassword, String newPassword) {
        if (user.getPassword() == null || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw ApiException.badRequest("Current password is incorrect");
        }
        if (!newPassword.matches(StrongPassword.REGEX)) {
            throw ApiException.badRequest(StrongPassword.MESSAGE);
        }
        user.setPassword(passwordEncoder.encode(newPassword));
        // Sign out every session, this one included: old access tokens stop working right away,
        // and old refresh tokens can't mint new ones. The user signs in again with the new password.
        user.revokeAccessTokens();
        userRepository.save(user);
        refreshTokenRepository.revokeAllForUser(user.getId());
    }

    @Override
    @Transactional
    public void deleteUser(String email) {
        UserModel user = requireUser(email);
        expenseRepository.deleteByUser(user);
        budgetRepository.deleteByUserId(user.getId());
        dealService.deleteAllForUser(user.getId());
        bankService.disconnectAll(user.getId());
        refreshTokenRepository.deleteByUserId(user.getId());
        resetTokenRepository.deleteByUserId(user.getId());
        userRepository.delete(user);
    }

    @Override
    @Transactional
    public UserModel handleOAuthLogin(String email, String name, String avatarUrl) {
        String normalized = TokenHasher.normalizeEmail(email);
        UserModel user = userRepository.findByEmailIgnoreCase(normalized).orElse(null);
        if (user == null) {
            user = new UserModel();
            user.setEmail(normalized);
            user.setName(name != null && !name.isBlank() ? name : normalized);
            user.setIsOauthUser(true);
            user.setCreatedAt(Instant.now());
        } else if (!user.hasVerifiedEmail() && user.getPassword() != null) {
            // Signup never proved who owned this address, but Google just did. Whoever set the password may be
            // someone else, so it and every session they hold stop working. The owner can set a new one by email.
            user.setPassword(null);
            user.setIsOauthUser(true);
            user.revokeAccessTokens();
            refreshTokenRepository.revokeAllForUser(user.getId());
            log.info("Account id={} claimed through Google; unverified password removed", user.getId());
        }
        user.setEmailVerified(true);
        if (avatarUrl != null && !avatarUrl.isBlank()) {
            user.setAvatarUrl(avatarUrl);
        }
        return userRepository.save(user);
    }

    private UserModel requireUser(String email) {
        return userRepository.findByEmailIgnoreCase(TokenHasher.normalizeEmail(email))
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
