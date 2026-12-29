package com.springboot.api.expensetracker.profile;

import com.springboot.api.expensetracker.model.UserModel;

/**
 * What mutual followers can see on your profile. Nobody else sees any of it. Single assets have their own switch
 * ({@code showOnProfile}). In a change, a field left out (null) stays as it is.
 */
public record PrivacySettings(Boolean photos, Boolean netWorth, Boolean spending, Boolean posts, Boolean comments,
                              Boolean level) {

    public static PrivacySettings of(UserModel u) {
        return new PrivacySettings(u.sharesPhotos(), u.sharesNetWorth(), u.sharesSpending(), u.sharesPosts(),
                u.sharesComments(), u.sharesLevel());
    }

    void applyTo(UserModel u) {
        if (photos != null) u.setSharePhotos(photos);
        if (netWorth != null) u.setShareNetWorth(netWorth);
        if (spending != null) u.setShareSpending(spending);
        if (posts != null) u.setSharePosts(posts);
        if (comments != null) u.setShareComments(comments);
        if (level != null) u.setShareLevel(level);
    }
}
