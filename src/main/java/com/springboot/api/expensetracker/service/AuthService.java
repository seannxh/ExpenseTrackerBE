package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.dto.LoginRequest;
import com.springboot.api.expensetracker.dto.SignupRequest;
import com.springboot.api.expensetracker.dto.UpdateUserRequest;
import com.springboot.api.expensetracker.model.UserModel;

import java.util.Map;

public interface AuthService {
    Map<String, String> signup(SignupRequest model);
    Map<String, String> login(LoginRequest model);
    Map<String, String> refreshToken(String refreshToken);
    void logout(String refreshToken, boolean allDevices, String authenticatedEmail);
    UserProfile me(String email);
    UserModel updateUser(UpdateUserRequest request, String email);
    void changePassword(String email, String currentPassword, String newPassword);
    void deleteUser(String email);

    /** Finds or creates the user for a verified OAuth identity and returns it. */
    UserModel handleOAuthLogin(String email, String name, String avatarUrl);

    /** Issues an access + refresh token pair and records the refresh token server-side. */
    Map<String, String> issueTokens(UserModel user);

    /** New tokens for a user who has just proven who they are another way (a Google sign-in code). */
    Map<String, String> issueTokensForEmail(String email);
}
