package com.springboot.api.expensetracker.dto;

import com.springboot.api.expensetracker.model.UserModel;

import java.time.Instant;

public record UserProfile(Long id, String name, String email, String avatarUrl, boolean oauthUser, Instant createdAt) {
    public static UserProfile from(UserModel u) {
        return new UserProfile(u.getId(), u.getName(), u.getEmail(), u.getAvatarUrl(), u.isOauthUser(), u.getCreatedAt());
    }
}
