package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.repository.UserRepository;

import com.springboot.api.expensetracker.community.DealPost;
import com.springboot.api.expensetracker.community.DealPostRepository;
import com.springboot.api.expensetracker.community.DealStatus;
import com.springboot.api.expensetracker.community.ReportRequest;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * One-to-one messages between friends. The app polls for new ones (no paid realtime service): it asks for messages
 * after the last id it has every few seconds while a chat is open, and for the unread count less often.
 */
@Service
@Transactional
public class MessageService {

    static final int PAGE = 50;
    static final int MAX_CONVERSATIONS = 50;
    static final int PREVIEW_LENGTH = 80;
    static final String UNREADABLE = "This message couldn't be read.";
    private static final Logger log = LoggerFactory.getLogger(MessageService.class);

    private final ConversationRepository conversations;
    private final UserRepository users;
    private final DirectMessageRepository messages;
    private final MessageReportRepository reports;
    private final DealPostRepository posts;
    private final FriendService friends;
    private final ProfileService profiles;
    private final MessageCipher cipher;
    private final Clock clock = Clock.systemUTC();

    public MessageService(ConversationRepository conversations, UserRepository users,
                          DirectMessageRepository messages, MessageReportRepository reports, DealPostRepository posts,
                          FriendService friends, ProfileService profiles, MessageCipher cipher) {
        this.conversations = conversations;
        this.users = users;
        this.messages = messages;
        this.reports = reports;
        this.posts = posts;
        this.friends = friends;
        this.profiles = profiles;
        this.cipher = cipher;
    }

    /** Your chats, newest first. Chats with anyone either of you blocked are left out. */
    @Transactional(readOnly = true)
    public List<ConversationSummary> conversations(String email) {
        UserModel me = profiles.requireUser(email);
        List<Conversation> mine = conversations.findRecentOf(me.getId(), PageRequest.of(0, MAX_CONVERSATIONS)).stream()
                .filter(c -> !friends.blockedEitherWay(me.getId(), c.otherThan(me.getId())))
                .toList();
        Map<Long, String> names = profiles.usernamesOf(mine.stream().map(c -> c.otherThan(me.getId())).toList());
        List<ConversationSummary> out = new ArrayList<>();
        for (Conversation c : mine) {
            Long other = c.otherThan(me.getId());
            if (!names.containsKey(other)) {
                continue;
            }
            DirectMessage last = messages.findFirstByConversationIdOrderByIdDesc(c.getId()).orElse(null);
            if (last == null) {
                continue;
            }
            out.add(new ConversationSummary(names.get(other), preview(last), last.getSenderId().equals(me.getId()),
                    last.getCreatedAt(), messages.countUnreadIn(c.getId(), me.getId(), c.readUpToFor(me.getId())),
                    friends.areFriends(me.getId(), other)));
        }
        return out;
    }

    /**
     * Messages with one person, oldest first. With {@code after}, only newer messages (for polling); with
     * {@code before}, the page before that id (for scrolling up); with neither, the latest page.
     */
    @Transactional(readOnly = true)
    public ChatResponse chat(String username, Long after, Long before, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = visibleChatPartner(me, username);
        Long other = them.getUserId();
        boolean canMessage = friends.areFriends(me.getId(), other);
        Conversation c = conversations.findByLowUserIdAndHighUserId(Math.min(me.getId(), other), Math.max(me.getId(), other))
                .orElse(null);
        if (c == null) {
            return new ChatResponse(them.getUsername(), canMessage, List.of(), false);
        }
        List<DirectMessage> found;
        boolean hasOlder;
        if (after != null) {
            found = messages.findNewer(c.getId(), after, PageRequest.of(0, PAGE * 2));
            hasOlder = false;
        } else {
            List<DirectMessage> newestFirst = new ArrayList<>(messages.findOlder(c.getId(),
                    before == null ? Long.MAX_VALUE : before, PageRequest.of(0, PAGE + 1)));
            hasOlder = newestFirst.size() > PAGE;
            if (hasOlder) {
                newestFirst.remove(newestFirst.size() - 1);
            }
            Collections.reverse(newestFirst);
            found = newestFirst;
        }
        return new ChatResponse(them.getUsername(), canMessage, toResponses(found, me), hasOlder);
    }

    /** Sends a message to a friend. Only friends can message each other. */
    public MessageResponse send(SendMessageRequest request, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = visibleChatPartner(me, request.to());
        Long other = them.getUserId();
        if (other.equals(me.getId())) {
            throw ApiException.badRequest("You can't message yourself.");
        }
        if (!friends.areFriends(me.getId(), other)) {
            throw ApiException.badRequest("You can only message friends.");
        }
        if (!cipher.isConfigured()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Messages aren't set up on this server yet.");
        }
        String body = request.body() == null || request.body().isBlank() ? null : request.body().strip();
        if (body == null && request.sharedPostId() == null) {
            throw ApiException.badRequest("Write a message or pick a deal to share.");
        }
        if (request.sharedPostId() != null && !canSee(me.getId(), request.sharedPostId())) {
            throw ApiException.notFound("Deal not found");
        }
        Long conversationId = conversationFor(me.getId(), other);
        DirectMessage m = new DirectMessage();
        m.setConversation(conversations.getReferenceById(conversationId));
        m.setConversationId(conversationId);
        m.setSender(me);
        m.setSenderId(me.getId());
        m.setSealedBody(body == null ? null : cipher.seal(body, conversationId, me.getId()));
        m.setSharedPostId(request.sharedPostId());
        m.setCreatedAt(Instant.now(clock));
        messages.saveAndFlush(m);
        conversations.touch(conversationId, m.getCreatedAt());
        markRead(conversationId, me.getId(), other, m.getId());
        return toResponses(List.of(m), me).get(0);
    }

    /** Marks everything up to {@code upTo} in your chat with this person as read. Never moves the marker back. */
    public void markRead(String username, long upTo, String email) {
        UserModel me = profiles.requireUser(email);
        UserProfile them = visibleChatPartner(me, username);
        Long other = them.getUserId();
        conversations.findByLowUserIdAndHighUserId(Math.min(me.getId(), other), Math.max(me.getId(), other))
                .ifPresent(c -> markRead(c.getId(), me.getId(), other, Math.min(upTo, messages.maxId(c.getId()))));
    }

    @Transactional(readOnly = true)
    public long unreadCount(String email) {
        return conversations.countUnread(profiles.requireUser(email).getId());
    }

    /** Flags a message you received for review. Reporting twice counts once. */
    public void report(Long messageId, ReportRequest request, String email) {
        UserModel me = profiles.requireUser(email);
        DirectMessage m = messages.findById(messageId)
                .filter(x -> !x.getSenderId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Message not found"));
        conversations.findById(m.getConversationId())
                .filter(c -> c.getLowUserId().equals(me.getId()) || c.getHighUserId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Message not found"));
        if (reports.existsByMessageIdAndReporterId(messageId, me.getId())) {
            return;
        }
        MessageReport r = new MessageReport();
        r.setMessage(m);
        r.setMessageId(m.getId());
        r.setReporter(me);
        r.setReporterId(me.getId());
        r.setReason(request.reason());
        r.setNote(request.note() == null || request.note().isBlank() ? null : request.note().strip());
        r.setCreatedAt(Instant.now(clock));
        reports.saveAndFlush(r);
    }

    private void markRead(Long conversationId, Long meId, Long other, long upTo) {
        if (meId < other) {
            conversations.markLowRead(conversationId, meId, upTo);
        } else {
            conversations.markHighRead(conversationId, meId, upTo);
        }
    }

    /**
     * The pair's conversation, made here on the first message. It is made in this same transaction: made in a
     * separate one, the row was committed after this transaction had already taken its snapshot, so on the live
     * database (TiDB) the first message to a new friend failed with a 500 while the second worked.
     */
    private Long conversationFor(Long a, Long b) {
        long low = Math.min(a, b);
        long high = Math.max(a, b);
        var existing = conversations.findByLowUserIdAndHighUserId(low, high);
        if (existing.isPresent()) {
            return existing.get().getId();
        }
        Conversation c = new Conversation();
        c.setLowUser(users.getReferenceById(low));
        c.setLowUserId(low);
        c.setHighUser(users.getReferenceById(high));
        c.setHighUserId(high);
        c.setCreatedAt(Instant.now(clock));
        try {
            return conversations.saveAndFlush(c).getId();
        } catch (DataIntegrityViolationException e) {
            // Both friends sent their very first message at the same moment, and the other one made the chat.
            throw ApiException.conflict("That didn't go through. Please send it again.");
        }
    }

    /** Same "not found" as anywhere else when they blocked you. */
    private UserProfile visibleChatPartner(UserModel me, String username) {
        UserProfile them = friends.findVisible(me, username);
        if (friends.blockedEitherWay(me.getId(), them.getUserId())) {
            throw ApiException.notFound("User not found");
        }
        return them;
    }

    /** A post the viewer could open in the deals feed: live, and not by someone either of them blocked. */
    private boolean canSee(Long viewerId, Long postId) {
        return posts.findById(postId).filter(p -> visibleTo(viewerId, p)).isPresent();
    }

    private boolean visibleTo(Long viewerId, DealPost p) {
        if (p.getAuthorId().equals(viewerId)) {
            return true;
        }
        return p.getStatus() == DealStatus.VISIBLE && !friends.blockedEitherWay(viewerId, p.getAuthorId());
    }

    private List<MessageResponse> toResponses(List<DirectMessage> list, UserModel me) {
        Set<Long> postIds = list.stream().map(DirectMessage::getSharedPostId).filter(id -> id != null)
                .collect(Collectors.toCollection(HashSet::new));
        Map<Long, DealPost> shared = posts.findAllById(postIds).stream()
                .collect(Collectors.toMap(DealPost::getId, Function.identity()));
        Map<Long, String> authors = profiles.usernamesOf(shared.values().stream().map(DealPost::getAuthorId)
                .collect(Collectors.toSet()));
        return list.stream().map(m -> new MessageResponse(m.getId(), m.getSenderId().equals(me.getId()), textOf(m),
                card(m.getSharedPostId(), shared, authors, me.getId()), m.getCreatedAt())).toList();
    }

    private SharedPostCard card(Long postId, Map<Long, DealPost> shared, Map<Long, String> authors, Long viewerId) {
        if (postId == null) {
            return null;
        }
        DealPost p = shared.get(postId);
        if (p == null || !visibleTo(viewerId, p)) {
            return SharedPostCard.unavailable(postId);
        }
        return new SharedPostCard(p.getId(), true, p.getTitle(), p.getStore(), p.getPrice(), p.getCategory(),
                p.getUrl(), p.getVideoUrl(), p.isHasImage(), authors.getOrDefault(p.getAuthorId(), ProfileService.UNKNOWN));
    }

    /** The message text: unsealed, or as saved for messages from before encryption. Null for a share with no text. */
    private String textOf(DirectMessage m) {
        if (m.getSealedBody() == null) {
            return m.getBody();
        }
        try {
            return cipher.open(m.getSealedBody(), m.getConversationId(), m.getSenderId());
        } catch (IllegalStateException e) {
            // One unreadable message (changed key, damaged row) shouldn't take the whole chat down.
            log.warn("message.unreadable id={} reason={}", m.getId(), e.getMessage());
            return UNREADABLE;
        }
    }

    private String preview(DirectMessage m) {
        String text = textOf(m);
        if (text == null) {
            return "Shared a deal";
        }
        return shorten(text.replaceAll("\\s+", " "));
    }

    /** Cuts a preview to {@link #PREVIEW_LENGTH} characters without splitting an emoji in half. */
    static String shorten(String b) {
        if (b.codePointCount(0, b.length()) <= PREVIEW_LENGTH) {
            return b;
        }
        return b.substring(0, b.offsetByCodePoints(0, PREVIEW_LENGTH - 1)) + "…";
    }
}
