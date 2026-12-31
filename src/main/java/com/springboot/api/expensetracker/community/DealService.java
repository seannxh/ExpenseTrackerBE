package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.dto.PageResponse;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.service.ExpenseServiceImplement;
import com.springboot.api.expensetracker.social.FriendService;
import com.springboot.api.expensetracker.social.ProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.RoundingMode;
import java.net.URI;
import java.net.URISyntaxException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The deals community: posts, votes, replies, photos, reports and blocks. Anyone signed in can read and post; only the
 * author can edit or delete. The moderation agent checks every new or edited post and reply; enough reports hide an
 * item for review; blocking someone hides their posts and replies from you. Reviewers work in {@link ReviewService}.
 *
 * <p>The moderation check can take many seconds, so it runs before anything is saved and with no transaction open: a
 * slow check never holds a database connection. Nothing is stored until it answers, so an unchecked post is never
 * there to be seen, and if the server stops midway the author simply posts again. If the check itself fails, the item
 * is saved as held for a reviewer. In those methods every read needs a transaction of its own: a lookup outside one
 * keeps its connection until the method ends.
 */
@Service
@Transactional
public class DealService {

    static final int MAX_PAGE_SIZE = 50;
    static final int DEFAULT_PAGE_SIZE = 20;
    static final int DEFAULT_REPORT_HIDE_THRESHOLD = 3;
    static final int MAX_COMMENTS_PER_MINUTE = 10;
    /** JPQL "not in" can't take an empty list; no user has this id. */
    private static final Long NO_USER = -1L;

    private static final Sort NEWEST = Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
    private static final Sort TOP = Sort.by(Sort.Order.desc("score"), Sort.Order.desc("createdAt"), Sort.Order.desc("id"));

    private final DealPostRepository posts;
    private final DealVoteRepository votes;
    private final DealReportRepository reports;
    private final UserBlockRepository blocks;
    private final DealCommentRepository comments;
    private final DealCommentReportRepository commentReports;
    private final DealImageRepository images;
    private final DealSaveRepository saves;
    private final ModerationDecisionRepository decisions;
    private final ModerationAgent moderator;
    private final UserRepository users;
    private final ProfileService profiles;
    private final FriendService friends;
    private final int reportHideThreshold;
    private final Clock clock;
    private final TransactionTemplate transaction;
    /** Replies being checked right now, per author. They count toward the limit, though they aren't saved yet. */
    private final Map<Long, Integer> repliesInCheck = new ConcurrentHashMap<>();

    @Autowired
    public DealService(DealPostRepository posts, DealVoteRepository votes, DealReportRepository reports,
                       UserBlockRepository blocks, DealCommentRepository comments,
                       DealCommentReportRepository commentReports, DealImageRepository images,
                       DealSaveRepository saves, ModerationDecisionRepository decisions, ModerationAgent moderator, UserRepository users,
                       ProfileService profiles, FriendService friends, PlatformTransactionManager transactions,
                       @Value("${app.community.report-hide-threshold:" + DEFAULT_REPORT_HIDE_THRESHOLD + "}") int reportHideThreshold) {
        this(posts, votes, reports, blocks, comments, commentReports, images, saves, decisions, moderator, users,
                profiles, friends, transactions, reportHideThreshold, Clock.systemUTC());
    }

    DealService(DealPostRepository posts, DealVoteRepository votes, DealReportRepository reports,
                UserBlockRepository blocks, DealCommentRepository comments, DealCommentReportRepository commentReports,
                DealImageRepository images, DealSaveRepository saves, ModerationDecisionRepository decisions,
                ModerationAgent moderator,
                UserRepository users, ProfileService profiles, FriendService friends,
                PlatformTransactionManager transactions, int reportHideThreshold, Clock clock) {
        this.posts = posts;
        this.votes = votes;
        this.reports = reports;
        this.blocks = blocks;
        this.comments = comments;
        this.commentReports = commentReports;
        this.images = images;
        this.saves = saves;
        this.decisions = decisions;
        this.moderator = moderator;
        this.users = users;
        this.profiles = profiles;
        this.friends = friends;
        this.reportHideThreshold = Math.max(1, reportHideThreshold);
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactions);
    }

    // ---------------------------------------------------------------- posts

    /**
     * {@code sort}: "new" (default) or "top". {@code category} optional, one of the app's spending categories.
     * {@code videoOnly} keeps only posts with a video link, for the swipeable video feed.
     */
    @Transactional(readOnly = true)
    public DealFeedPage feed(String sort, String category, boolean videoOnly, Integer page, Integer size,
                             String email) {
        return feed(sort, category, videoOnly, page, size, null, email);
    }

    /**
     * Live deals from people you follow, newest first. Pages by number, or by {@code cursor} (the last page's
     * {@code nextCursor}) like the main feed.
     */
    @Transactional(readOnly = true)
    public DealFeedPage following(Integer page, Integer size, String cursor, String email) {
        UserModel me = requireUser(email);
        int p = page == null ? 0 : page;
        int s = pageSize(p, size);
        List<Long> hidden = hiddenFor(me);
        if (cursor == null) {
            Page<DealPost> found = posts.findLiveFromFollowed(me.getId(), DealStatus.VISIBLE, liveSince(), hidden,
                    PageRequest.of(p, s, NEWEST));
            List<DealPost> rows = found.getContent();
            String next = found.isLast() || rows.isEmpty() ? null : postCursor(FeedCursor.NEW, rows.get(rows.size() - 1));
            return new DealFeedPage(toResponses(rows, me), next, found.getNumber(), found.getSize(),
                    found.getTotalElements(), found.getTotalPages(), found.isFirst(), found.isLast());
        }
        FeedCursor after = FeedCursor.decode(cursor, FeedCursor.NEW);
        boolean has = after != null;
        List<DealPost> rows = posts.findLiveFromFollowedAfter(me.getId(), DealStatus.VISIBLE, liveSince(), hidden, has,
                has ? after.time() : Instant.EPOCH, has ? after.id() : 0L, PageRequest.of(0, s + 1));
        boolean more = rows.size() > s;
        if (more) {
            rows = rows.subList(0, s);
        }
        long total = posts.findLiveFromFollowed(me.getId(), DealStatus.VISIBLE, liveSince(), hidden,
                PageRequest.of(0, 1)).getTotalElements();
        String next = more ? postCursor(FeedCursor.NEW, rows.get(rows.size() - 1)) : null;
        return new DealFeedPage(toResponses(rows, me), next, 0, s, total, (int) Math.ceil(total / (double) s),
                !has, !more);
    }

    /**
     * With {@code cursor} (the last page's {@code nextCursor}), pages by position instead of page number, so posts
     * that arrive while someone scrolls don't shift the next page. Every page carries a {@code nextCursor}, so the app
     * can switch to cursors after any page.
     */
    @Transactional(readOnly = true)
    public DealFeedPage feed(String sort, String category, boolean videoOnly, Integer page, Integer size,
                             String cursor, String email) {
        UserModel me = requireUser(email);
        int p = page == null ? 0 : page;
        int s = pageSize(p, size);
        String cat = category == null || category.isBlank() ? null : validCategory(category);
        boolean top = sortFor(sort) == TOP;
        List<Long> hidden = hiddenFor(me);
        String kind = top ? FeedCursor.TOP : FeedCursor.NEW;
        if (cursor == null) {
            Page<DealPost> found = posts.findLive(DealStatus.VISIBLE, cat, liveSince(), hidden, videoOnly,
                    PageRequest.of(p, s, top ? TOP : NEWEST));
            List<DealPost> rows = found.getContent();
            String next = found.isLast() || rows.isEmpty() ? null : postCursor(kind, rows.get(rows.size() - 1));
            return new DealFeedPage(toResponses(rows, me), next, found.getNumber(), found.getSize(),
                    found.getTotalElements(), found.getTotalPages(), found.isFirst(), found.isLast());
        }
        FeedCursor after = FeedCursor.decode(cursor, kind);
        boolean has = after != null;
        Instant time = has ? after.time() : Instant.EPOCH;
        long id = has ? after.id() : 0L;
        PageRequest limit = PageRequest.of(0, s + 1);
        List<DealPost> rows = top
                ? posts.findLiveTopAfter(DealStatus.VISIBLE, cat, liveSince(), hidden, videoOnly, has,
                has ? after.score() : 0, time, id, limit)
                : posts.findLiveNewAfter(DealStatus.VISIBLE, cat, liveSince(), hidden, videoOnly, has, time, id, limit);
        boolean more = rows.size() > s;
        if (more) {
            rows = rows.subList(0, s);
        }
        long total = posts.findLive(DealStatus.VISIBLE, cat, liveSince(), hidden, videoOnly, PageRequest.of(0, 1))
                .getTotalElements();
        String next = more ? postCursor(kind, rows.get(rows.size() - 1)) : null;
        return new DealFeedPage(toResponses(rows, me), next, 0, s, total, (int) Math.ceil(total / (double) s),
                !has, !more);
    }

    /** Deals you saved, newest save first. Pages by number, or by {@code cursor} like the feed. */
    @Transactional(readOnly = true)
    public DealFeedPage saved(Integer page, Integer size, String cursor, String email) {
        UserModel me = requireUser(email);
        int p = page == null ? 0 : page;
        int s = pageSize(p, size);
        List<Long> hidden = hiddenFor(me);
        FeedCursor after = cursor == null ? null : FeedCursor.decode(cursor, FeedCursor.SAVED);
        boolean has = after != null;
        // Page numbers are turned into an offset over the same keyset query, so both modes see the same order.
        List<Object[]> rows = posts.findSavedAfter(me.getId(), DealStatus.VISIBLE, hidden, has,
                has ? after.time() : Instant.EPOCH, has ? after.id() : 0L,
                cursor == null ? PageRequest.of(p, s) : PageRequest.of(0, s + 1));
        boolean more;
        if (cursor == null) {
            more = !posts.findSavedAfter(me.getId(), DealStatus.VISIBLE, hidden, false, Instant.EPOCH, 0L,
                    PageRequest.of((p + 1) * s, 1)).isEmpty();
        } else {
            more = rows.size() > s;
            if (more) {
                rows = rows.subList(0, s);
            }
        }
        long total = posts.findSaved(me.getId(), DealStatus.VISIBLE, hidden, PageRequest.of(0, 1)).getTotalElements();
        String next = null;
        if (more && !rows.isEmpty()) {
            Object[] lastRow = rows.get(rows.size() - 1);
            next = new FeedCursor(FeedCursor.SAVED, 0, (Instant) lastRow[1], (Long) lastRow[2]).encode();
        }
        List<DealPost> list = rows.stream().map(r -> (DealPost) r[0]).toList();
        return new DealFeedPage(toResponses(list, me), next, cursor == null ? p : 0, s, total,
                (int) Math.ceil(total / (double) s), cursor == null ? p == 0 : !has, !more);
    }

    private static int pageSize(int page, Integer size) {
        int s = size == null ? DEFAULT_PAGE_SIZE : size;
        if (page < 0 || s < 1 || s > MAX_PAGE_SIZE) {
            throw ApiException.badRequest("page must be 0 or more and size between 1 and " + MAX_PAGE_SIZE + ".");
        }
        return s;
    }

    private static String postCursor(String kind, DealPost last) {
        return new FeedCursor(kind, kind.equals(FeedCursor.TOP) ? last.getScore() : 0, last.getCreatedAt(), last.getId()).encode();
    }

    /** Saves or unsaves a deal for yourself. Nobody else sees what you saved. */
    public DealPostResponse save(Long id, boolean saved, String email) {
        UserModel me = requireUser(email);
        findOthersVisible(id, me);
        var existing = saves.findByPostIdAndUserId(id, me.getId());
        if (saved && existing.isEmpty()) {
            DealSave s = new DealSave();
            s.setPostId(id);
            s.setUserId(me.getId());
            s.setCreatedAt(now());
            saves.saveAndFlush(s);
        } else if (!saved) {
            existing.ifPresent(saves::delete);
            saves.flush();
        }
        return get(id, email);
    }

    private PageResponse<DealPostResponse> page(Page<DealPost> found, UserModel me) {
        List<DealPostResponse> content = toResponses(found.getContent(), me);
        return new PageResponse<>(content, found.getNumber(), found.getSize(), found.getTotalElements(),
                found.getTotalPages(), found.isFirst(), found.isLast());
    }

    @Transactional(readOnly = true)
    public DealPostResponse get(Long id, String email) {
        UserModel me = requireUser(email);
        return toResponses(List.of(findReadable(id, me)), me).get(0);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DealPostResponse create(DealPostRequest request, String email) {
        transaction.executeWithoutResult(tx -> requireUser(email));
        ModerationAgent.Result check = check(request, email);
        return transaction.execute(tx -> {
            UserModel me = requireUser(email);
            DealPost post = new DealPost();
            post.setAuthorId(me.getId());
            post.setCreatedAt(now());
            return save(post, request, check, me);
        });
    }

    /** The old version stays up while the new one is checked. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public DealPostResponse update(Long id, DealPostRequest request, String email) {
        transaction.executeWithoutResult(tx -> findEditable(id, requireUser(email)));
        ModerationAgent.Result check = check(request, email);
        return transaction.execute(tx -> {
            UserModel me = requireUser(email);
            DealPost post = findEditable(id, me); // it may have been deleted or reported meanwhile
            post.setUpdatedAt(Instant.now(clock));
            return save(post, request, check, me);
        });
    }

    private DealPost findEditable(Long id, UserModel me) {
        DealPost post = findOwned(id, me);
        if (post.getStatus() != DealStatus.VISIBLE) {
            throw ApiException.conflict("This deal is under review, so it can't be edited right now.");
        }
        return post;
    }

    public void delete(Long id, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOwned(id, me);
        removePosts(List.of(post.getId()));
    }

    /** Sets, changes or clears (0) the caller's vote and returns the post with its new score. */
    public DealPostResponse vote(Long id, int value, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOthersVisible(id, me);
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

    // ---------------------------------------------------------------- photos

    /** Adds or replaces the deal's one photo. JPEG, PNG or WebP, decided from the bytes. */
    public DealPostResponse setImage(Long id, byte[] bytes, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOwned(id, me);
        if (bytes == null || bytes.length == 0) {
            throw ApiException.badRequest("Pick a photo first.");
        }
        if (bytes.length > DealImage.MAX_BYTES) {
            throw ApiException.badRequest("That photo is too large. Try a smaller one.");
        }
        String type = imageType(bytes);
        if (type == null) {
            throw ApiException.badRequest("Photos can be JPEG, PNG or WebP.");
        }
        DealImage image = images.findByPostId(id).orElseGet(DealImage::new);
        image.setPostId(id);
        image.setContentType(type);
        image.setData(bytes);
        images.saveAndFlush(image);
        post.setHasImage(true);
        posts.saveAndFlush(post);
        return toResponses(List.of(post), me).get(0);
    }

    public void removeImage(Long id, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOwned(id, me);
        images.deleteByPostIdIn(List.of(id));
        post.setHasImage(false);
        posts.saveAndFlush(post);
    }

    /** The photo, for anyone who can see the post. */
    @Transactional(readOnly = true)
    public DealImage image(Long id, String email) {
        UserModel me = requireUser(email);
        findReadable(id, me);
        return images.findByPostId(id).orElseThrow(() -> ApiException.notFound("No photo on this deal"));
    }

    static String imageType(byte[] b) {
        if (b.length < 12) {
            return null;
        }
        if ((b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if ((b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
            return "image/png";
        }
        if (b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') {
            return "image/webp";
        }
        return null;
    }

    // ---------------------------------------------------------------- replies

    /** Replies under a post, oldest first, without people you blocked. Your own held replies show to you. */
    @Transactional(readOnly = true)
    public List<CommentResponse> comments(Long postId, String email) {
        UserModel me = requireUser(email);
        findReadable(postId, me);
        List<DealComment> thread = comments.findThread(postId, DealStatus.VISIBLE, me.getId(), hiddenFor(me));
        Map<Long, String> authors = profiles.usernamesOf(thread.stream().map(DealComment::getAuthorId).collect(Collectors.toSet()));
        return thread.stream().map(c -> toResponse(c, authors.getOrDefault(c.getAuthorId(), ProfileService.UNKNOWN), me)).toList();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public CommentResponse addComment(Long postId, CommentRequest request, String email) {
        Long authorId = transaction.execute(tx -> requireUser(email).getId());
        String body = request.body().trim();
        repliesInCheck.merge(authorId, 1, Integer::sum);
        try {
            String title = transaction.execute(tx -> {
                UserModel me = requireUser(email);
                DealPost post = findOthersVisible(postId, me);
                requireReplyAllowance(authorId, repliesInCheck.getOrDefault(authorId, 1));
                threadOf(request.parentId(), post);
                return post.getTitle();
            });
            ModerationAgent.Result check = moderator.review("reply", Map.of("deal_title", title, "reply", body), email);
            return transaction.execute(tx -> saveReply(postId, request.parentId(), body, check, email));
        } finally {
            repliesInCheck.computeIfPresent(authorId, (id, n) -> n > 1 ? n - 1 : null);
        }
    }

    /** Looks everything up again: the post or the reply being answered may have gone while the check ran. */
    private CommentResponse saveReply(Long postId, Long parentId, String body, ModerationAgent.Result check, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOthersVisible(postId, me);
        requireReplyAllowance(me.getId(), 1);
        DealComment c = new DealComment();
        c.setPostId(post.getId());
        c.setParentId(threadOf(parentId, post));
        c.setAuthorId(me.getId());
        c.setBody(body);
        c.setCreatedAt(Instant.now(clock));
        c.setStatus(statusFor(check.verdict()));
        comments.saveAndFlush(c);
        record(ModerationDecision.TargetType.COMMENT, c.getId(), check);
        if (c.getStatus() == DealStatus.VISIBLE) {
            posts.addToCommentCount(post.getId(), 1);
        }
        return toResponse(c, profiles.profileOf(me).getUsername(), me);
    }

    private void requireReplyAllowance(Long authorId, int more) {
        Instant minuteAgo = Instant.now(clock).minus(Duration.ofMinutes(1));
        if (comments.countByAuthorIdAndCreatedAtAfter(authorId, minuteAgo) + more > MAX_COMMENTS_PER_MINUTE) {
            throw ApiException.tooManyRequests("You're replying very fast. Please wait a minute.");
        }
    }

    /** One level deep: answering a reply joins that reply's thread. */
    private Long threadOf(Long parentId, DealPost post) {
        if (parentId == null) {
            return null;
        }
        DealComment parent = comments.findById(parentId)
                .filter(x -> x.getPostId().equals(post.getId()) && x.getStatus() == DealStatus.VISIBLE)
                .orElseThrow(() -> ApiException.notFound("Reply not found"));
        return parent.getParentId() != null ? parent.getParentId() : parent.getId();
    }

    public void deleteComment(Long commentId, String email) {
        UserModel me = requireUser(email);
        DealComment c = comments.findById(commentId).filter(x -> x.getAuthorId().equals(me.getId()))
                .orElseThrow(() -> ApiException.notFound("Reply not found"));
        removeComment(c);
    }

    public void reportComment(Long commentId, ReportRequest request, String email) {
        UserModel me = requireUser(email);
        DealComment c = findOthersVisibleComment(commentId, me);
        if (c.getAuthorId().equals(me.getId())) {
            throw ApiException.badRequest("You can't report your own reply.");
        }
        if (commentReports.existsByCommentIdAndReporterId(commentId, me.getId())) {
            return;
        }
        DealCommentReport report = new DealCommentReport();
        report.setCommentId(commentId);
        report.setReporterId(me.getId());
        report.setReason(request.reason());
        report.setNote(blankToNull(request.note()));
        report.setCreatedAt(Instant.now(clock));
        commentReports.saveAndFlush(report);
        if (commentReports.countByCommentId(commentId) >= reportHideThreshold) {
            setStatus(c, DealStatus.UNDER_REVIEW);
        }
    }

    public void blockCommentAuthor(Long commentId, String email) {
        UserModel me = requireUser(email);
        DealComment c = comments.findById(commentId).orElseThrow(() -> ApiException.notFound("Reply not found"));
        block(me, c.getAuthorId());
    }

    // ---------------------------------------------------------------- reports and blocks

    /**
     * Flags a post for review. Reporting twice counts once. When {@code reportHideThreshold} different people have
     * reported it, the post leaves every feed until a reviewer restores it (the author still sees it).
     */
    public void report(Long id, ReportRequest request, String email) {
        UserModel me = requireUser(email);
        DealPost post = findOthersVisible(id, me);
        if (post.getAuthorId().equals(me.getId())) {
            throw ApiException.badRequest("You can't report your own deal.");
        }
        if (reports.existsByPostIdAndReporterId(id, me.getId())) {
            return;
        }
        DealReport report = new DealReport();
        report.setPostId(id);
        report.setReporterId(me.getId());
        report.setReason(request.reason());
        report.setNote(blankToNull(request.note()));
        report.setCreatedAt(Instant.now(clock));
        reports.saveAndFlush(report);
        if (reports.countByPostId(id) >= reportHideThreshold) {
            post.setStatus(DealStatus.UNDER_REVIEW);
            posts.saveAndFlush(post);
        }
    }

    /**
     * Hides every post and reply by this post's author from the caller, and ends any friendship or friend request
     * between them, the same as blocking from their profile. The author isn't told.
     */
    public void blockAuthor(Long postId, String email) {
        UserModel me = requireUser(email);
        DealPost post = posts.findById(postId).orElseThrow(() -> ApiException.notFound("Deal not found"));
        block(me, post.getAuthorId());
    }

    private void block(UserModel me, Long authorId) {
        if (authorId.equals(me.getId())) {
            throw ApiException.badRequest("You can't block yourself.");
        }
        friends.cutTies(me.getId(), authorId);
        if (blocks.existsByBlockerIdAndBlockedId(me.getId(), authorId)) {
            return;
        }
        UserBlock block = new UserBlock();
        block.setBlockerId(me.getId());
        block.setBlockedId(authorId);
        block.setCreatedAt(Instant.now(clock));
        blocks.saveAndFlush(block);
    }

    @Transactional(readOnly = true)
    public List<BlockedUserResponse> blocked(String email) {
        UserModel me = requireUser(email);
        List<UserBlock> mine = blocks.findByBlockerIdOrderByCreatedAtDesc(me.getId());
        Map<Long, String> names = profiles.usernamesOf(mine.stream().map(UserBlock::getBlockedId).toList());
        return mine.stream()
                .map(b -> new BlockedUserResponse(b.getId(),
                        names.getOrDefault(b.getBlockedId(), ProfileService.UNKNOWN), b.getCreatedAt()))
                .toList();
    }

    public void unblock(Long blockId, String email) {
        UserModel me = requireUser(email);
        UserBlock block = blocks.findByIdAndBlockerId(blockId, me.getId())
                .orElseThrow(() -> ApiException.notFound("Block not found"));
        blocks.delete(block);
    }

    // ---------------------------------------------------------------- account deletion

    /** Called when an account is deleted: removes everything they put in the community and takes their votes back. */
    public void deleteAllForUser(Long userId) {
        for (DealVote v : votes.findByUserId(userId)) {
            posts.addToScore(v.getPostId(), -v.getValue());
        }
        votes.deleteByUserId(userId);
        saves.deleteByUserId(userId);
        reports.deleteByReporterId(userId);
        commentReports.deleteByReporterId(userId);
        blocks.deleteAllInvolving(userId);
        for (DealComment c : comments.findByAuthorId(userId)) {
            removeComment(c);
        }
        List<Long> own = posts.findIdsByAuthorId(userId);
        if (!own.isEmpty()) {
            removePosts(own);
        }
    }

    // ---------------------------------------------------------------- shared with ReviewService

    /** Applies a decision to a reply and keeps the post's reply count in step with what people can see. */
    void setStatus(DealComment c, DealStatus status) {
        boolean wasVisible = c.getStatus() == DealStatus.VISIBLE;
        c.setStatus(status);
        comments.saveAndFlush(c);
        boolean nowVisible = status == DealStatus.VISIBLE;
        if (wasVisible != nowVisible) {
            posts.addToCommentCount(c.getPostId(), nowVisible ? 1 : -1);
        }
    }

    /** For the review queue, which only reviewers see. Everyone else sees the @username. */
    static String firstName(UserModel user) {
        if (user == null || user.getName() == null || user.getName().isBlank() || user.getName().contains("@")) {
            return "Ledgerly user";
        }
        return user.getName().trim().split("\\s+")[0];
    }

    Map<Long, UserModel> authors(Set<Long> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        return users.findAllById(ids).stream().collect(Collectors.toMap(UserModel::getId, Function.identity()));
    }

    // ---------------------------------------------------------------- helpers

    /** Validates the text and asks the moderation agent about it. Touches no database: this is the slow part. */
    private ModerationAgent.Result check(DealPostRequest request, String email) {
        DealPost post = new DealPost();
        apply(post, request);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("title", post.getTitle());
        fields.put("details", post.getBody() == null ? "" : post.getBody());
        fields.put("store", post.getStore());
        fields.put("link", post.getUrl() == null ? "" : post.getUrl());
        fields.put("video_link", post.getVideoUrl() == null ? "" : post.getVideoUrl());
        return moderator.review("deal post", fields, email);
    }

    /** Saves the same text that was checked, with the status the check gave it. */
    private DealPostResponse save(DealPost post, DealPostRequest request, ModerationAgent.Result check, UserModel me) {
        apply(post, request);
        post.setStatus(statusFor(check.verdict()));
        posts.saveAndFlush(post);
        record(ModerationDecision.TargetType.POST, post.getId(), check);
        return toResponses(List.of(post), me).get(0);
    }

    /** Keeps what the agent decided, for the review queue. Nothing to keep when no agent ran. */
    private void record(ModerationDecision.TargetType type, Long id, ModerationAgent.Result r) {
        if (!r.fromModel()) {
            return;
        }
        ModerationDecision d = new ModerationDecision();
        d.setTargetType(type);
        d.setTargetId(id);
        d.setVerdict(r.verdict());
        d.setRule(r.rule());
        d.setReason(r.reason());
        d.setCreatedAt(Instant.now(clock));
        decisions.save(d);
    }

    private static DealStatus statusFor(ModerationVerdict v) {
        return switch (v) {
            case ALLOW -> DealStatus.VISIBLE;
            case HOLD -> DealStatus.UNDER_REVIEW;
            case REMOVE -> DealStatus.REMOVED;
        };
    }

    private void removeComment(DealComment c) {
        // Answers to a removed reply move up to the top level rather than vanish.
        for (DealComment child : comments.findByParentId(c.getId())) {
            child.setParentId(null);
            comments.save(child);
        }
        if (c.getStatus() == DealStatus.VISIBLE) {
            posts.addToCommentCount(c.getPostId(), -1);
        }
        commentReports.deleteByCommentIdIn(List.of(c.getId()));
        decisions.deleteTargets(ModerationDecision.TargetType.COMMENT, List.of(c.getId()));
        comments.delete(c);
        comments.flush();
    }

    private void removePosts(List<Long> ids) {
        List<Long> commentIds = comments.findIdsByPostIdIn(ids);
        if (!commentIds.isEmpty()) {
            commentReports.deleteByCommentIdIn(commentIds);
            decisions.deleteTargets(ModerationDecision.TargetType.COMMENT, commentIds);
        }
        comments.deleteByPostIdIn(ids);
        votes.deleteByPostIdIn(ids);
        saves.deleteByPostIdIn(ids);
        reports.deleteByPostIdIn(ids);
        images.deleteByPostIdIn(ids);
        decisions.deleteTargets(ModerationDecision.TargetType.POST, ids);
        posts.deleteAllByIdInBatch(ids);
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
        String video = blankToNull(r.videoUrl());
        post.setVideoUrl(video == null ? null : VideoLinks.validate(video));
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

    /** Microseconds, as MySQL keeps them, so a feed cursor matches the stored time exactly. */
    private Instant now() {
        return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    /** A day of slack so a deal ending "today" stays up for people behind UTC. */
    private LocalDate liveSince() {
        return LocalDate.now(clock).minusDays(1);
    }

    private List<Long> hiddenFor(UserModel me) {
        List<Long> hidden = new ArrayList<>(blocks.findBlockedIds(me.getId()));
        hidden.add(NO_USER);
        return hidden;
    }

    /** Visible posts by people you haven't blocked, plus your own whatever their status. */
    private DealPost findReadable(Long id, UserModel me) {
        return posts.findById(id)
                .filter(p -> p.getAuthorId().equals(me.getId())
                        || (p.getStatus() == DealStatus.VISIBLE && !blocks.existsByBlockerIdAndBlockedId(me.getId(), p.getAuthorId())))
                .orElseThrow(() -> ApiException.notFound("Deal not found"));
    }

    /** A post you can act on (vote, reply, report): visible, and not by someone you blocked. */
    private DealPost findOthersVisible(Long id, UserModel me) {
        return posts.findById(id)
                .filter(p -> p.getStatus() == DealStatus.VISIBLE)
                .filter(p -> p.getAuthorId().equals(me.getId())
                        || !blocks.existsByBlockerIdAndBlockedId(me.getId(), p.getAuthorId()))
                .orElseThrow(() -> ApiException.notFound("Deal not found"));
    }

    private DealComment findOthersVisibleComment(Long id, UserModel me) {
        DealComment c = comments.findById(id)
                .filter(x -> x.getStatus() == DealStatus.VISIBLE)
                .filter(x -> x.getAuthorId().equals(me.getId())
                        || !blocks.existsByBlockerIdAndBlockedId(me.getId(), x.getAuthorId()))
                .orElseThrow(() -> ApiException.notFound("Reply not found"));
        findOthersVisible(c.getPostId(), me);
        return c;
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
        Map<Long, String> authors = profiles.usernamesOf(page.stream().map(DealPost::getAuthorId).collect(Collectors.toSet()));
        Set<Long> mySaves = Set.copyOf(saves.findSavedAmong(me.getId(), ids));
        return page.stream().map(p -> new DealPostResponse(p.getId(), p.getTitle(), p.getBody(), p.getCategory(),
                p.getStore(), p.getUrl(), p.getPrice(), p.getChannel(), p.getCity(), p.getExpiresOn(),
                p.getVideoUrl(), p.isHasImage(), p.getStatus(),
                p.getScore(), p.getCommentCount(), authors.getOrDefault(p.getAuthorId(), ProfileService.UNKNOWN),
                mySaves.contains(p.getId()),
                p.getAuthorId().equals(me.getId()), myVotes.getOrDefault(p.getId(), 0),
                p.getCreatedAt(), p.getUpdatedAt())).toList();
    }

    private static CommentResponse toResponse(DealComment c, String authorUsername, UserModel me) {
        return new CommentResponse(c.getId(), c.getPostId(), c.getParentId(), c.getBody(), c.getStatus(), authorUsername,
                c.getAuthorId().equals(me.getId()), c.getCreatedAt());
    }

    private static String clean(String s) {
        return s == null ? null : s.trim();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
