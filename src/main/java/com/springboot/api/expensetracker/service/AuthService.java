package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.UserProfile;
import com.springboot.api.expensetracker.model.LoginModel;
import com.springboot.api.expensetracker.model.SignupModel;
import com.springboot.api.expensetracker.model.UpdateUserModel;
import com.springboot.api.expensetracker.model.UserModel;

import java.util.Map;

public interface AuthService {
    Map<String, String> signup(SignupModel model);
    Map<String, String> login(LoginModel model);
    Map<String, String> refreshToken(String refreshToken);
    void logout(String refreshToken, boolean allDevices, String authenticatedEmail);
    UserProfile me(String email);
    UserModel updateUser(UpdateUserModel request, String email);
    void changePassword(String email, String currentPassword, String newPassword);
    void deleteUser(String email);

    /** Finds or creates the user for a verified OAuth identity and returns it. */
    UserModel handleOAuthLogin(String email, String name, String avatarUrl);

    /** Issues an access + refresh token pair and records the refresh token server-side. */
    Map<String, String> issueTokens(UserModel user);
}
