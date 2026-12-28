package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.community.UserBlock;
import com.springboot.api.expensetracker.community.UserBlockRepository;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finding people by username, friend requests, friends and blocking. Someone who blocked you looks like they don't
 * exist: you can't find them, add them or message them. Blocking someone also ends the friendship and drops any
 * requests between you.
 */
@Service
@Transactional
public class FriendService {

    static final int MAX_PENDING_SENT = 200;
    static final int SEARCH_LIMIT = 20;
    static final int MIN_SEARCH_LENGTH = 2;
    private static final Long NO_USER = -1L;

    private final FriendRequestRepository requests;
    private final FriendshipRepository friendships;
    private final FollowRepository follows;
    private final ConversationRepository conversations;
    private final DirectMessageRepository messages;
    private final UserBlockRepository blocks;
    private final UserProfileRepository profileRows;
    private final ProfileService profiles;
    private final UserRepository users;
    private final Clock clock = Clock.systemUTC();

    public FriendService(FriendRequestRepository requests, FriendshipRepository friendships, FollowRepository follows,
                         ConversationRepository conversations, DirectMessageRepository messages,
                         UserBlockRepository blocks, UserProfileRepository profileRows, ProfileService profiles,
                         UserRepository users) {
        this.requests = requests;
        this.friendships = friendships;
        this.follows = follows;
        this.conversations = conversations;
        this.messages = messages;
        this.blocks = blocks;
        this.profileRows = profileRows;
        this.profiles = profiles;
        this.users = users;
    }

    /** One person by username, with how you stand with them. */
    public PersonResponse person(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = findVisible(me, username);
        return describe(me.getId(), them);
    }

    /** People whose username starts with {@code query}, not counting you or anyone either of you blocked. */
    public List<PersonResponse> search(String query, String email) {
        UserModel me = profiles.requireUser(email);
        profiles.profileOf(me);
        String prefix = UsernameRules.normalize(query);
        if (prefix.length() < MIN_SEARCH_LENGTH) {
            return List.of();
        }
        Set<Long> excluded = new HashSet<>(blocks.findBlockedIds(me.getId()));
        excluded.addAll(blockedMeIds(me.getId()));
        excluded.add(me.getId());
        excluded.add(NO_USER);
        return profileRows.search(ProfileService.prefixPattern(prefix), excluded, PageRequest.of(0, SEARCH_LIMIT))
                .stream().map(p -> describe(me.getId(), p)).toList();
    }

    /**
     * Sends a friend request. If they already sent you one, this accepts it instead. Sending again while one is
     * waiting, or to a friend, changes nothing.
     */
    public PersonResponse sendRequest(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = findVisible(me, username);
        Long other = them.getUserId();
        if (other.equals(me.getId())) {
            throw ApiException.badRequest("You can't add yourself.");
        }
        if (blocks.existsByBlockerIdAndBlockedId(me.getId(), other)) {
            throw ApiException.badRequest("Unblock @" + them.getUsername() + " first.");
        }
        if (areFriends(me.getId(), other)) {
            return describe(me.getId(), them);
        }
        var theirs = requests.findBySenderIdAndRecipientId(other, me.getId());
        if (theirs.isPresent()) {
            befriend(theirs.get());
            return describe(me.getId(), them);
        }
        if (requests.findBySenderIdAndRecipientId(me.getId(), other).isPresent()) {
            return describe(me.getId(), them);
        }
        if (requests.countBySenderId(me.getId()) >= MAX_PENDING_SENT) {
            throw ApiException.tooManyRequests("You have too many requests waiting. Cancel some first.");
        }
        FriendRequest r = new FriendRequest();
        r.setSender(me);
        r.setSenderId(me.getId());
        r.setRecipient(users.getReferenceById(other));
        r.setRecipientId(other);
        r.setCreatedAt(Instant.now(clock));
        try {
            requests.saveAndFlush(r);
        } catch (DataIntegrityViolationException e) {
            // A double tap sent it twice at once; the first one stands.
        }
        return describe(me.getId(), them);
    }

    /** Your requests inbox. Requests from people you blocked, or who blocked you, are left out. */
    @Transactional(readOnly = true)
    public FriendRequestsResponse requests(String email) {
        UserModel me = profiles.requireUser(email);
        Set<Long> hidden = hiddenFrom(me.getId());
        List<FriendRequest> in = requests.findByRecipientIdOrderByCreatedAtDesc(me.getId()).stream()
                .filter(r -> !hidden.contains(r.getSenderId())).toList();
        List<FriendRequest> out = requests.findBySenderIdOrderByCreatedAtDesc(me.getId()).stream()
                .filter(r -> !hidden.contains(r.getRecipientId())).toList();
        Set<Long> ids = new HashSet<>();
        in.forEach(r -> ids.add(r.getSenderId()));
        out.forEach(r -> ids.add(r.getRecipientId()));
        Map<Long, String> names = profiles.usernamesOf(ids);
        return new FriendRequestsResponse(
                in.stream().filter(r -> names.containsKey(r.getSenderId())).map(r -> new PersonResponse(
                        names.get(r.getSenderId()), Relationship.REQUEST_RECEIVED, r.getId(), r.getCreatedAt())).toList(),
                out.stream().filter(r -> names.containsKey(r.getRecipientId())).map(r -> new PersonResponse(
                        names.get(r.getRecipientId()), Relationship.REQUEST_SENT, r.getId(), r.getCreatedAt())).toList());
    }

    /** How many requests are waiting on you, for a badge. */
    @Transactional(readOnly = true)
    public int incomingCount(String email) {
        return requests(email).incoming().size();
    }

    public PersonResponse accept(Long requestId, String email) {
        UserModel me = profiles.requireUser(email);
        FriendRequest r = incoming(requestId, me);
        befriend(r);
        return describe(me.getId(), profiles.profileOf(users.getReferenceById(r.getSenderId())));
    }

    /** Declining is silent: the sender just stops seeing it as waiting. */
    public void decline(Long requestId, String email) {
        UserModel me = profiles.requireUser(email);
        requests.delete(incoming(requestId, me));
    }

    public void cancel(Long requestId, String email) {
        UserModel me = profiles.requireUser(email);
        FriendRequest r = requests.findById(requestId)
                .filter(x -> x.getSenderId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Request not found"));
        requests.delete(r);
    }

    @Transactional(readOnly = true)
    public List<PersonResponse> friends(String email) {
        UserModel me = profiles.requireUser(email);
        Set<Long> hidden = hiddenFrom(me.getId());
        List<Friendship> mine = friendships.findAllOf(me.getId()).stream()
                .filter(f -> !hidden.contains(f.otherThan(me.getId()))).toList();
        Map<Long, String> names = profiles.usernamesOf(mine.stream().map(f -> f.otherThan(me.getId())).toList());
        return mine.stream()
                .filter(f -> names.containsKey(f.otherThan(me.getId())))
                .map(f -> new PersonResponse(names.get(f.otherThan(me.getId())), Relationship.FRIENDS, null, f.getCreatedAt()))
                .sorted(Comparator.comparing(PersonResponse::username))
                .toList();
    }

    public void unfriend(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = profiles.requireByUsername(username);
        Long other = them.getUserId();
        friendships.deletePair(Math.min(me.getId(), other), Math.max(me.getId(), other));
    }

    /**
     * Blocks someone: ends the friendship, drops requests both ways, and marks your chat with them as read so it
     * stops counting as unread. They aren't told. Blocking twice changes nothing.
     */
    public void block(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = profiles.requireByUsername(username);
        Long other = them.getUserId();
        if (other.equals(me.getId())) {
            throw ApiException.badRequest("You can't block yourself.");
        }
        cutTies(me.getId(), other);
        if (!blocks.existsByBlockerIdAndBlockedId(me.getId(), other)) {
            UserBlock b = new UserBlock();
            b.setBlockerId(me.getId());
            b.setBlockedId(other);
            b.setCreatedAt(Instant.now(clock));
            blocks.saveAndFlush(b);
        }
    }

    public void unblock(String username, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = profiles.requireByUsername(username);
        blocks.findByBlockerIdOrderByCreatedAtDesc(me.getId()).stream()
                .filter(b -> b.getBlockedId().equals(them.getUserId()))
                .forEach(blocks::delete);
    }

    /**
     * Ends the friendship, drops requests and removes follows both ways between two people. Also called when someone is blocked from a deal
     * post, so blocking works the same wherever it starts.
     */
    public void cutTies(Long a, Long b) {
        long low = Math.min(a, b);
        long high = Math.max(a, b);
        friendships.deletePair(low, high);
        requests.deleteBetween(a, b);
        follows.deleteBetween(a, b);
        conversations.findByLowUserIdAndHighUserId(low, high).ifPresent(c -> {
            long last = messages.maxId(c.getId());
            conversations.markLowRead(c.getId(), low, last);
            conversations.markHighRead(c.getId(), high, last);
        });
    }

    /** Friends, and neither has blocked the other. */
    @Transactional(readOnly = true)
    public boolean areFriends(Long a, Long b) {
        return friendships.existsByLowUserIdAndHighUserId(Math.min(a, b), Math.max(a, b)) && !blockedEitherWay(a, b);
    }

    @Transactional(readOnly = true)
    public boolean blockedEitherWay(Long a, Long b) {
        return blocks.existsByBlockerIdAndBlockedId(a, b) || blocks.existsByBlockerIdAndBlockedId(b, a);
    }

    /**
     * The profile with this username, unless that person blocked you: then it's "not found", exactly as if they
     * didn't exist. People you blocked still show, so you can unblock them.
     */
    UserProfile findVisible(UserModel me, String username) {
        UserProfile them = profiles.requireByUsername(username);
        if (blocks.existsByBlockerIdAndBlockedId(them.getUserId(), me.getId())) {
            throw ApiException.notFound("User not found");
        }
        return them;
    }

    private void befriend(FriendRequest r) {
        long low = Math.min(r.getSenderId(), r.getRecipientId());
        long high = Math.max(r.getSenderId(), r.getRecipientId());
        requests.deleteBetween(low, high);
        if (!friendships.existsByLowUserIdAndHighUserId(low, high)) {
            Friendship f = new Friendship();
            f.setLowUser(users.getReferenceById(low));
            f.setLowUserId(low);
            f.setHighUser(users.getReferenceById(high));
            f.setHighUserId(high);
            f.setCreatedAt(Instant.now(clock));
            friendships.saveAndFlush(f);
        }
    }

    private FriendRequest incoming(Long requestId, UserModel me) {
        return requests.findById(requestId)
                .filter(r -> r.getRecipientId().equals(me.getId()))
                .filter(r -> !blockedEitherWay(me.getId(), r.getSenderId()))
                .orElseThrow(() -> ApiException.notFound("Request not found"));
    }

    PersonResponse describe(Long meId, UserProfile them) {
        Long other = them.getUserId();
        if (other.equals(meId)) {
            return new PersonResponse(them.getUsername(), Relationship.SELF, null, null);
        }
        if (blocks.existsByBlockerIdAndBlockedId(meId, other)) {
            return new PersonResponse(them.getUsername(), Relationship.BLOCKED, null, null);
        }
        long low = Math.min(meId, other);
        long high = Math.max(meId, other);
        if (friendships.existsByLowUserIdAndHighUserId(low, high)) {
            return new PersonResponse(them.getUsername(), Relationship.FRIENDS, null, null);
        }
        var sent = requests.findBySenderIdAndRecipientId(meId, other);
        if (sent.isPresent()) {
            return new PersonResponse(them.getUsername(), Relationship.REQUEST_SENT, sent.get().getId(), sent.get().getCreatedAt());
        }
        var received = requests.findBySenderIdAndRecipientId(other, meId);
        if (received.isPresent()) {
            return new PersonResponse(them.getUsername(), Relationship.REQUEST_RECEIVED, received.get().getId(),
                    received.get().getCreatedAt());
        }
        return new PersonResponse(them.getUsername(), Relationship.NONE, null, null);
    }

    private Set<Long> hiddenFrom(Long meId) {
        Set<Long> hidden = new HashSet<>(blocks.findBlockedIds(meId));
        hidden.addAll(blockedMeIds(meId));
        return hidden;
    }

    /** People who blocked {@code meId}. */
    private Set<Long> blockedMeIds(Long meId) {
        return new HashSet<>(blocks.findBlockerIds(meId));
    }
}
