package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.community.ReportRequest;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;

/**
 * Usernames, friends and messages. Every endpoint needs a signed-in user, and none returns anyone's name or email:
 * other people are always shown by @username.
 */
@RestController
@RequestMapping("/api")
public class SocialController {

    private final ProfileService profiles;
    private final FriendService friends;
    private final MessageService messages;
    private final FollowService follows;

    public SocialController(ProfileService profiles, FriendService friends, MessageService messages,
                            FollowService follows) {
        this.profiles = profiles;
        this.friends = friends;
        this.messages = messages;
        this.follows = follows;
    }

    // ---------- Your profile ----------

    @GetMapping("/profile")
    public ProfileResponse me(Authentication auth) {
        return profiles.me(auth.getName());
    }

    @PutMapping("/profile/username")
    public ProfileResponse changeUsername(@Valid @RequestBody UsernameRequest request, Authentication auth) {
        return profiles.changeUsername(request.username(), auth.getName());
    }

    @GetMapping("/profile/username-check")
    public UsernameCheckResponse check(@RequestParam String username, Authentication auth) {
        return profiles.check(username, auth.getName());
    }

    // ---------- People ----------

    @GetMapping("/people")
    public List<PersonResponse> search(@RequestParam(name = "q") String query, Authentication auth) {
        return friends.search(query, auth.getName());
    }

    /** Someone's profile page: how you stand with them, and their follower and following counts. */
    @GetMapping("/people/{username}")
    public PublicProfileResponse person(@PathVariable String username, Authentication auth) {
        return follows.profile(username, auth.getName());
    }

    // ---------- Following ----------

    @PostMapping("/people/{username}/follow")
    public PublicProfileResponse follow(@PathVariable String username, Authentication auth) {
        return follows.follow(username, auth.getName());
    }

    @DeleteMapping("/people/{username}/follow")
    public PublicProfileResponse unfollow(@PathVariable String username, Authentication auth) {
        return follows.unfollow(username, auth.getName());
    }

    /** Stops someone following you. */
    @DeleteMapping("/people/{username}/follower")
    public Map<String, String> removeFollower(@PathVariable String username, Authentication auth) {
        follows.removeFollower(username, auth.getName());
        return Map.of("message", "Removed from your followers");
    }

    @GetMapping("/people/{username}/followers")
    public FollowListResponse followers(@PathVariable String username, @RequestParam(required = false) Integer page,
                                        Authentication auth) {
        return follows.followers(username, page, auth.getName());
    }

    @GetMapping("/people/{username}/following")
    public FollowListResponse following(@PathVariable String username, @RequestParam(required = false) Integer page,
                                        Authentication auth) {
        return follows.following(username, page, auth.getName());
    }

    @PostMapping("/people/{username}/block")
    public Map<String, String> block(@PathVariable String username, Authentication auth) {
        friends.block(username, auth.getName());
        return Map.of("message", "Blocked. They can't find you, add you or message you.");
    }

    @DeleteMapping("/people/{username}/block")
    public Map<String, String> unblock(@PathVariable String username, Authentication auth) {
        friends.unblock(username, auth.getName());
        return Map.of("message", "Unblocked");
    }

    // ---------- Friends ----------

    @GetMapping("/friends")
    public List<PersonResponse> friends(Authentication auth) {
        return friends.friends(auth.getName());
    }

    @DeleteMapping("/friends/{username}")
    public Map<String, String> unfriend(@PathVariable String username, Authentication auth) {
        friends.unfriend(username, auth.getName());
        return Map.of("message", "Removed from friends");
    }

    @GetMapping("/friends/requests")
    public FriendRequestsResponse requests(Authentication auth) {
        return friends.requests(auth.getName());
    }

    /** POST with an exact path, so the rate limiter can count it. */
    @PostMapping("/friends/requests")
    public PersonResponse sendRequest(@Valid @RequestBody FriendRequestBody body, Authentication auth) {
        return friends.sendRequest(body.username(), auth.getName());
    }

    @PostMapping("/friends/requests/{id}/accept")
    public PersonResponse accept(@PathVariable Long id, Authentication auth) {
        return friends.accept(id, auth.getName());
    }

    @PostMapping("/friends/requests/{id}/decline")
    public Map<String, String> decline(@PathVariable Long id, Authentication auth) {
        friends.decline(id, auth.getName());
        return Map.of("message", "Request declined");
    }

    @DeleteMapping("/friends/requests/{id}")
    public Map<String, String> cancel(@PathVariable Long id, Authentication auth) {
        friends.cancel(id, auth.getName());
        return Map.of("message", "Request canceled");
    }

    // ---------- Messages ----------

    @GetMapping("/messages")
    public List<ConversationSummary> conversations(Authentication auth) {
        return messages.conversations(auth.getName());
    }

    /** POST with an exact path, so the rate limiter can count it. */
    @PostMapping("/messages")
    public MessageResponse send(@Valid @RequestBody SendMessageRequest request, Authentication auth) {
        return messages.send(request, auth.getName());
    }

    @GetMapping("/messages/unread")
    public Map<String, Long> unread(Authentication auth) {
        return Map.of("messages", messages.unreadCount(auth.getName()),
                "friendRequests", (long) friends.incomingCount(auth.getName()));
    }

    @GetMapping("/messages/with/{username}")
    public ChatResponse chat(@PathVariable String username,
                             @RequestParam(required = false) Long after,
                             @RequestParam(required = false) Long before,
                             Authentication auth) {
        return messages.chat(username, after, before, auth.getName());
    }

    @PostMapping("/messages/with/{username}/read")
    public Map<String, String> markRead(@PathVariable String username, @RequestBody Map<String, Long> body,
                                        Authentication auth) {
        Long upTo = body.get("upTo");
        messages.markRead(username, upTo == null ? Long.MAX_VALUE : upTo, auth.getName());
        return Map.of("message", "ok");
    }

    @PostMapping("/messages/{id}/report")
    public Map<String, String> report(@PathVariable Long id, @Valid @RequestBody ReportRequest request,
                                      Authentication auth) {
        messages.report(id, request, auth.getName());
        return Map.of("message", "Thanks, we'll take a look.");
    }
}
