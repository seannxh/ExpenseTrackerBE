package com.springboot.api.expensetracker.social;

import org.springframework.http.HttpStatus;
import com.springboot.api.expensetracker.community.DealPostRepository;
import com.springboot.api.expensetracker.community.DealStatus;
import com.springboot.api.expensetracker.community.UserBlockRepository;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Following, like on X or Instagram: one tap, no approval, one way. People who blocked each other can't follow each
 * other, blocking removes follows both ways, and blocked people are left out of every count and list.
 */
@Service
@Transactional
public class FollowService {

    static final int MAX_FOLLOWING = 5000;
    static final int PAGE_SIZE = 50;
    private static final Long NO_USER = -1L;

    private final FollowRepository follows;
    private final FriendService friends;
    private final ProfileService profiles;
    private final UserBlockRepository blocks;
    private final DealPostRepository posts;
    private final UserRepository users;
    private final Clock clock = Clock.systemUTC();

    public FollowService(FollowRepository follows, FriendService friends, ProfileService profiles,
                         UserBlockRepository blocks, DealPostRepository posts, UserRepository users) {
        this.follows = follows;
        this.friends = friends;
        this.profiles = profiles;
        this.blocks = blocks;
        this.posts = posts;
        this.users = users;
    }

    /** Following twice changes nothing. */
    public PublicProfileResponse follow(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = friends.findVisible(me, username);
        Long other = them.getUserId();
        if (other.equals(me.getId())) {
            throw ApiException.badRequest("You can't follow yourself.");
        }
        if (blocks.existsByBlockerIdAndBlockedId(me.getId(), other)) {
            throw ApiException.badRequest("Unblock @" + them.getUsername() + " first.");
        }
        if (!follows.existsByFollowerIdAndFollowedId(me.getId(), other)) {
            if (follows.countByFollowerId(me.getId()) >= MAX_FOLLOWING) {
                throw ApiException.tooManyRequests("You're following as many people as you can.");
            }
            Follow f = new Follow();
            f.setFollower(me);
            f.setFollowerId(me.getId());
            f.setFollowed(users.getReferenceById(other));
            f.setFollowedId(other);
            f.setCreatedAt(Instant.now(clock));
            try {
                follows.saveAndFlush(f);
            } catch (DataIntegrityViolationException e) {
                // A double tap followed twice at once; the first one stands.
            }
        }
        return profile(me, them);
    }

    public PublicProfileResponse unfollow(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = friends.findVisible(me, username);
        follows.deletePair(me.getId(), them.getUserId());
        return profile(me, them);
    }

    /** Lets a follower go: they stop following you. They aren't told. */
    public void removeFollower(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = profiles.requireByUsername(username);
        follows.deletePair(them.getUserId(), me.getId());
    }

    @Transactional(readOnly = true)
    public PublicProfileResponse profile(String username, String email) {
        UserModel me = profiles.requireUser(email);
        return profile(me, friends.findVisible(me, username));
    }

    @Transactional(readOnly = true)
    public FollowListResponse followers(String username, Integer page, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = friends.findVisible(me, username);
        requireProfileVisible(me.getId(), them.getUserId());
        return list(follows.followersOf(them.getUserId(), hiddenFrom(me.getId()), pageOf(page)), true, me.getId());
    }

    @Transactional(readOnly = true)
    public FollowListResponse following(String username, Integer page, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = friends.findVisible(me, username);
        requireProfileVisible(me.getId(), them.getUserId());
        return list(follows.followingOf(them.getUserId(), hiddenFrom(me.getId()), pageOf(page)), false, me.getId());
    }

    /**
     * The lists are part of the profile, so they follow its rule: only you and people you follow each other with
     * can see them. Anyone else gets the same answer as for the rest of a private profile.
     */
    private void requireProfileVisible(Long meId, Long otherId) {
        boolean visible = meId.equals(otherId)
                || (follows.existsByFollowerIdAndFollowedId(meId, otherId) && follows.existsByFollowerIdAndFollowedId(otherId, meId));
        if (!visible) {
            throw new ApiException(HttpStatus.FORBIDDEN, "This account is private. Follow each other to see who they follow.");
        }
    }

    /** Your own counts, for the Settings and profile header. */
    @Transactional(readOnly = true)
    public long[] countsFor(Long userId) {
        Set<Long> hidden = hiddenFrom(userId);
        return new long[]{follows.countFollowers(userId, hidden), follows.countFollowing(userId, hidden)};
    }

    private PublicProfileResponse profile(UserModel me, UserProfile them) {
        PersonResponse p = friends.describe(me.getId(), them);
        Long other = them.getUserId();
        Set<Long> hidden = hiddenFrom(me.getId());
        return new PublicProfileResponse(them.getUsername(), p.relationship(), p.requestId(), p.since(),
                follows.countFollowers(other, hidden), follows.countFollowing(other, hidden),
                follows.existsByFollowerIdAndFollowedId(me.getId(), other),
                follows.existsByFollowerIdAndFollowedId(other, me.getId()),
                posts.countByAuthorIdAndStatus(other, DealStatus.VISIBLE));
    }

    private FollowListResponse list(Page<Follow> found, boolean followers, Long meId) {
        List<Long> ids = found.getContent().stream().map(f -> followers ? f.getFollowerId() : f.getFollowedId()).toList();
        Map<Long, String> names = profiles.usernamesOf(ids);
        Set<Long> iFollow = ids.isEmpty() ? Set.of() : new HashSet<>(follows.followedAmong(meId, ids));
        List<FollowListResponse.Entry> people = ids.stream()
                .filter(names::containsKey)
                .map(id -> new FollowListResponse.Entry(names.get(id), iFollow.contains(id)))
                .toList();
        return new FollowListResponse(people, found.getNumber(), found.isLast());
    }

    private static PageRequest pageOf(Integer page) {
        int p = page == null ? 0 : page;
        if (p < 0) {
            throw ApiException.badRequest("page must be 0 or more.");
        }
        return PageRequest.of(p, PAGE_SIZE);
    }

    private Set<Long> hiddenFrom(Long meId) {
        Set<Long> hidden = new HashSet<>(blocks.findBlockedIds(meId));
        hidden.addAll(blocks.findBlockerIds(meId));
        hidden.add(NO_USER);
        return hidden;
    }
}
