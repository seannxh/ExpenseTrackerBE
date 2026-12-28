package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.community.UserBlockRepository;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Usernames. Every account gets one made from its name or email the first time anything needs it, and the person
 * can change it once per cooldown (30 days by default). Other people only ever see the username, never the name or
 * email.
 */
@Service
@Transactional
public class ProfileService {

    static final String DEFAULT_COOLDOWN = "30d";
    /** Shown when a profile can't be found, such as for an account deleted a moment ago. */
    public static final String UNKNOWN = "ledgerly_user";

    private static final int SUFFIX_TRIES = 8;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserProfileRepository profiles;
    private final UserRepository users;
    private final ProfileCreator creator;
    private final FollowRepository follows;
    private final UserBlockRepository blocks;
    private final Duration cooldown;
    private final Clock clock;

    @Autowired
    public ProfileService(UserProfileRepository profiles, UserRepository users, ProfileCreator creator,
                          FollowRepository follows, UserBlockRepository blocks,
                          @Value("${app.social.username-change-cooldown:" + DEFAULT_COOLDOWN + "}") Duration cooldown) {
        this(profiles, users, creator, follows, blocks, cooldown, Clock.systemUTC());
    }

    ProfileService(UserProfileRepository profiles, UserRepository users, ProfileCreator creator,
                   FollowRepository follows, UserBlockRepository blocks, Duration cooldown, Clock clock) {
        this.profiles = profiles;
        this.users = users;
        this.creator = creator;
        this.follows = follows;
        this.blocks = blocks;
        this.cooldown = cooldown.isNegative() ? Duration.ZERO : cooldown;
        this.clock = clock;
    }

    public ProfileResponse me(String email) {
        return toResponse(profileOf(requireUser(email)));
    }

    /**
     * Changes the caller's username. Picking the name they already have is a no-op and doesn't start the cooldown.
     * The first change away from the made-up name is allowed at once.
     */
    public ProfileResponse changeUsername(String rawUsername, String email) {
        UserProfile profile = profileOf(requireUser(email));
        String wanted = UsernameRules.requireValid(rawUsername);
        if (wanted.equals(profile.getUsername())) {
            return toResponse(profile);
        }
        Instant allowedAt = nextChangeAllowedAt(profile);
        if (allowedAt != null) {
            throw ApiException.badRequest("You can change your username again after " + allowedAt + ".");
        }
        if (profiles.existsByUsername(wanted)) {
            throw ApiException.conflict(UsernameRules.TAKEN);
        }
        Instant now = Instant.now(clock);
        try {
            profiles.updateUsername(profile.getUserId(), wanted, now);
        } catch (DataIntegrityViolationException e) {
            // Someone else took it between the check and the save.
            throw ApiException.conflict(UsernameRules.TAKEN);
        }
        profile.setUsername(wanted);
        profile.setUsernameChangedAt(now);
        return toResponse(profile);
    }

    @Transactional(readOnly = true)
    public UsernameCheckResponse check(String rawUsername, String email) {
        UserProfile mine = profileOf(requireUser(email));
        String name = UsernameRules.normalize(rawUsername);
        String problem = UsernameRules.problemWith(name);
        if (problem != null) {
            return new UsernameCheckResponse(name, false, problem);
        }
        if (name.equals(mine.getUsername())) {
            return new UsernameCheckResponse(name, true, null);
        }
        if (profiles.existsByUsername(name)) {
            return new UsernameCheckResponse(name, false, UsernameRules.TAKEN);
        }
        return new UsernameCheckResponse(name, true, null);
    }

    /** The profile for this account, made now if it doesn't have one yet. */
    public UserProfile profileOf(UserModel user) {
        return profiles.findByUserId(user.getId()).orElseGet(() -> createFor(user));
    }

    /** Usernames for these accounts, making any that are missing. Accounts that no longer exist are left out. */
    public Map<Long, String> usernamesOf(Collection<Long> userIds) {
        Map<Long, String> found = new HashMap<>();
        if (userIds.isEmpty()) {
            return found;
        }
        profiles.findByUserIdIn(userIds).forEach(p -> found.put(p.getUserId(), p.getUsername()));
        Set<Long> missing = new HashSet<>(userIds);
        missing.removeAll(found.keySet());
        for (UserModel user : users.findAllById(missing)) {
            found.put(user.getId(), createFor(user).getUsername());
        }
        return found;
    }

    /** The profile with this username (an "@" in front is fine), or 404. */
    @Transactional(readOnly = true)
    public UserProfile requireByUsername(String rawUsername) {
        return profiles.findByUsername(UsernameRules.normalize(rawUsername))
                .orElseThrow(() -> ApiException.notFound("User not found"));
    }

    /** A LIKE pattern for usernames starting with {@code prefix}, with _ and % taken literally. */
    static String prefixPattern(String prefix) {
        return prefix.replace("!", "!!").replace("_", "!_").replace("%", "!%") + "%";
    }

    private UserProfile createFor(UserModel user) {
        String base = UsernameRules.baseFrom(user.getName(), user.getEmail());
        for (int attempt = 0; attempt <= SUFFIX_TRIES; attempt++) {
            String candidate = attempt == 0 ? base : base + suffix(attempt);
            if (UsernameRules.problemWith(candidate) != null || profiles.existsByUsername(candidate)) {
                continue;
            }
            try {
                UserProfile made = creator.create(user.getId(), candidate)
                        .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
                return profiles.findById(made.getId()).orElse(made);
            } catch (DataIntegrityViolationException e) {
                // Either the name was just taken, or another request made this user's profile first.
                var existing = profiles.findByUserId(user.getId());
                if (existing.isPresent()) {
                    return existing.get();
                }
            }
        }
        throw new IllegalStateException("Couldn't find a free username for user " + user.getId());
    }

    /** Four random digits at first, then longer ones if the short ones keep clashing. */
    private static String suffix(int attempt) {
        int digits = attempt <= 4 ? 4 : 5;
        int bound = (int) Math.pow(10, digits);
        return String.format("%0" + digits + "d", RANDOM.nextInt(bound));
    }

    private Instant nextChangeAllowedAt(UserProfile profile) {
        if (profile.getUsernameChangedAt() == null) {
            return null;
        }
        Instant at = profile.getUsernameChangedAt().plus(cooldown);
        return at.isAfter(Instant.now(clock)) ? at : null;
    }

    private ProfileResponse toResponse(UserProfile profile) {
        Set<Long> hidden = new HashSet<>(blocks.findBlockedIds(profile.getUserId()));
        hidden.addAll(blocks.findBlockerIds(profile.getUserId()));
        hidden.add(-1L);
        return new ProfileResponse(profile.getUsername(), nextChangeAllowedAt(profile), cooldown.toDays(),
                follows.countFollowers(profile.getUserId(), hidden), follows.countFollowing(profile.getUserId(), hidden));
    }

    UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
