package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.dto.LoginRequest;
import com.springboot.api.expensetracker.dto.SignupRequest;
import com.springboot.api.expensetracker.dto.UpdateUserRequest;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.security.SessionService;

public interface AuthService {
    SessionService.Tokens signup(SignupRequest model);
    SessionService.Tokens login(LoginRequest model);
    SessionService.Tokens refresh(String refreshId);
    void logout(String sessionId, String refreshId, boolean allDevices, String authenticatedEmail);
    UserProfile me(String email);
    UserModel updateUser(UpdateUserRequest request, String email);
    void changePassword(String email, String currentPassword, String newPassword);
    void deleteUser(String email);

    /** Finds or creates the user for a verified OAuth identity and returns it. */
    UserModel handleOAuthLogin(String email, String name, String avatarUrl);

    /** Starts a new session for a user who has just proven who they are another way (a Google sign-in code). */
    SessionService.Tokens startSessionForEmail(String email);

    /** The email of a signed-in user, for the response body. */
    String emailOf(Long userId);
}
