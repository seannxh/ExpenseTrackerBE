package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.dto.PageResponse;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.service.ExpenseServiceImplement;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Deal posts and votes: the first slice of the community. Anyone signed in can read and post; only the author can
 * edit or delete a post. Moderation and comments come in later changes.
 */
@Service
@Transactional
public class DealService {

    static final int MAX_PAGE_SIZE = 50;
    static final int DEFAULT_PAGE_SIZE = 20;

    private static final Sort NEWEST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    private static final Sort TOP = Sort.by(Sort.Order.desc("score"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final DealPostRepository posts;
    private final DealVoteRepository votes;
    private final UserRepository users;
    private final Clock clock;

    @Autowired
    public DealService(DealPostRepository posts, DealVoteRepository votes, UserRepository users) {
        this(posts, votes, users, Clock.systemUTC());
    }

    DealService(DealPostRepository posts, DealVoteRepository votes, UserRepository users, Clock clock) {
        this.posts = posts;
        this.votes = votes;
        this.users = users;
        this.clock = clock;
    }

    /** {@code sort}: "new" (default) or "top". {@code category} optional, one of the app's spending categories. */
    @Transactional(readOnly = true)
    public PageResponse<DealPostResponse> feed(String sort, String category, Integer page, Integer size, String email) {
        UserModel me = requireUser(email);
        int p = page == null ? 0 : page;
        int s = size == null ? DEFAULT_PAGE_SIZE : size;
        if (p < 0 || s < 1 || s > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("page must be 0 or more and size between 1 and " + MAX_PAGE_SIZE + ".");
        }
        String cat = category == null || category.isBlank() ? null : validCategory(category);
        Page<DealPost> found = posts.findLive(DealStatus.VISIBLE, cat, liveSince(),
                PageRequest.of(p, s, sortFor(sort)));
        List<DealPostResponse> content = toResponses(found.getContent(), me);
        return new PageResponse<>(content, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages(), found.isFirst(), found.isLast());
    }

    @Transactional(readOnly = true)
    public DealPostResponse get(Long id, String email) {
        UserModel me = requireUser(email);
        return toResponses(List.of(findReadable(id, me)), me).get(0);
    }

    public DealPostResponse create(DealPostRequest request, String email) {
        UserModel me = requireUser(email);
        DealPost post = new DealPost();
        post.setAuthorId(me.getId());
        apply(post, request);
        post.setStatus(DealStatus.VISIBLE);
        post.setCreatedAt(Instant.now(clock));
        posts.saveAndFlush(post);
        return toResponses(List.of(post), me).get(0);
    }

    public DealPostResponse update(Long id, DealPostRequest request, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOwned(id, me);
        apply(post, request);
        post.setUpdatedAt(Instant.now(clock));
        posts.saveAndFlush(post);
        return toResponses(List.of(post), me).get(0);
    }

    public void delete(Long id, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOwned(id, me);
        votes.deleteByPostIdIn(List.of(post.getId()));
        posts.delete(post);
    }

    /** Sets, changes or clears (0) the caller's vote and returns the post with its new score. */
    public DealPostResponse vote(Long id, int value, String email) {
        UserModel me = requireUser(email);
        DealPost post = posts.findById(id)
                .filter(p -> p.getStatus() == DealStatus.VISIBLE)
                .orElseThrow(() -> ApiException.notFound("Deal not found"));
        if (post.getAuthorId().equals(me.getId())) {
            throw ApiException.badRequest("You can't vote on your own deal.");
        }
        DealVote existing = votes.findByPostIdAndUserId(id, me.getId()).orElse(null);
        int previous = existing == null ? 0 : existing.getValue();
        if (value == previous) {
            return get(id, email);
        }
        if (value == 0) {
            votes.delete(existing);
        } else if (existing == null) {
            DealVote v = new DealVote();
            v.setPostId(id);
            v.setUserId(me.getId());
            v.setValue(value);
            votes.save(v);
        } else {
            existing.setValue(value);
            votes.save(existing);
        }
        votes.flush();
        posts.addToScore(id, value - previous);
        return get(id, email);
    }

    /** Called when an account is deleted: removes their posts and votes, and takes their votes off others' scores. */
    public void deleteAllForUser(Long userId) {
        for (DealVote v : votes.findByUserId(userId)) {
            posts.addToScore(v.getPostId(), -v.getValue());
        }
        votes.deleteByUserId(userId);
        List<Long> own = posts.findIdsByAuthorId(userId);
        if (!own.isEmpty()) {
            votes.deleteByPostIdIn(own);
        }
        posts.deleteByAuthorId(userId);
    }

    private void apply(DealPost post, DealPostRequest r) {
        post.setTitle(clean(r.title()));
        post.setBody(blankToNull(r.body()));
        post.setCategory(validCategory(r.category()));
        post.setStore(clean(r.store()));
        String url = blankToNull(r.url());
        if (url != null) {
            url = validUrl(url);
        } else if (r.channel() == DealChannel.ONLINE) {
            throw ApiException.badRequest("Online deals need a link.");
        }
        post.setUrl(url);
        post.setPrice(r.price() == null ? null : r.price().setScale(2, RoundingMode.HALF_UP));
        post.setChannel(r.channel());
        post.setCity(blankToNull(r.city()));
        if (r.expiresOn() != null && r.expiresOn().isBefore(liveSince())) {
            throw ApiException.badRequest("That deal has already ended.");
        }
        post.setExpiresOn(r.expiresOn());
    }

    /** Only http(s) links with a host: no javascript:, data: or relative links reach other people's screens. */
    static String validUrl(String raw) {
        try {
            URI uri = new URI(raw);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if (!Set.of("http", "https").contains(scheme) || uri.getHost() == null || uri.getHost().isBlank()) {
                throw ApiException.badRequest("Link must start with http:// or https://");
            }
            return uri.toString();
        } catch (URISyntaxException e) {
            throw ApiException.badRequest("Link isn't a valid web address.");
        }
    }

    private static String validCategory(String raw) {
        return ExpenseServiceImplement.formatAndValidateCategory(raw);
    }

    private static Sort sortFor(String sort) {
        if (sort == null || sort.isBlank() || sort.equalsIgnoreCase("new")) {
            return NEWEST;
        }
        if (sort.equalsIgnoreCase("top")) {
            return TOP;
        }
        throw ApiException.badRequest("sort must be new or top.");
    }

    /** A day of slack so a deal ending "today" stays up for people behind UTC. */
    private LocalDate liveSince() {
        return LocalDate.now(clock).minusDays(1);
    }

    /** Visible posts, plus your own whatever their status, so authors can see a post that is under review. */
    private DealPost findReadable(Long id, UserModel me) {
        return posts.findById(id)
                .filter(p -> p.getStatus() == DealStatus.VISIBLE || p.getAuthorId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Deal not found"));
    }

    /** Someone else's post reads as not found, so ids can't be probed. */
    private DealPost findOwned(Long id, UserModel me) {
        return posts.findById(id)
                .filter(p -> p.getAuthorId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Deal not found"));
    }

    private List<DealPostResponse> toResponses(List<DealPost> page, UserModel me) {
        if (page.isEmpty()) {
            return List.of();
        }
        List<Long> ids = page.stream().map(DealPost::getId).toList();
        Map<Long, Integer> myVotes = votes.findByUserIdAndPostIdIn(me.getId(), ids).stream()
                .collect(Collectors.toMap(DealVote::getPostId, DealVote::getValue));
        Set<Long> authorIds = page.stream().map(DealPost::getAuthorId).collect(Collectors.toSet());
        Map<Long, UserModel> authors = users.findAllById(authorIds).stream()
                .collect(Collectors.toMap(UserModel::getId, Function.identity()));
        return page.stream().map(p -> new DealPostResponse(p.getId(), p.getTitle(), p.getBody(), p.getCategory(),
                p.getStore(), p.getUrl(), p.getPrice(), p.getChannel(), p.getCity(), p.getExpiresOn(), p.getStatus(),
                p.getScore(), p.getCommentCount(), firstName(authors.get(p.getAuthorId())),
                p.getAuthorId().equals(me.getId()), myVotes.getOrDefault(p.getId(), 0),
                p.getCreatedAt(), p.getUpdatedAt())).toList();
    }

    /** First word of the display name only; the email never leaves the server. */
    static String firstName(UserModel user) {
        if (user == null || user.getName() == null || user.getName().isBlank() || user.getName().contains("@")) {
            return "Ledgerly user";
        }
        return user.getName().trim().split("\\s+")[0];
    }

    private static String clean(String s) {
        return s == null ? null : s.trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
