package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/**
 * Saves a new profile in its own transaction, so a clash on the unique username (two people grabbing the same name
 * at once) rolls back only this insert and the caller can try another name. Feeds that only read can still create a
 * missing profile for an older account.
 */
@Component
class ProfileCreator {

    private final UserProfileRepository profiles;
    private final UserRepository users;
    private final Clock clock;

    ProfileCreator(UserProfileRepository profiles, UserRepository users) {
        this.profiles = profiles;
        this.users = users;
        this.clock = Clock.systemUTC();
    }

    /** Empty when the user is gone; throws DataIntegrityViolationException when the name or the user already has one. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<UserProfile> create(Long userId, String username) {
        UserModel user = users.findById(userId).orElse(null);
        if (user == null) {
            return Optional.empty();
        }
        UserProfile profile = new UserProfile();
        profile.setUser(user);
        profile.setUserId(userId);
        profile.setUsername(username);
        profile.setCreatedAt(Instant.now(clock));
        return Optional.of(profiles.saveAndFlush(profile));
    }
}
