package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.UserModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The review queue: posts and replies the moderation agent held or removed, or that enough people reported.
 * Reviewers are the emails in {@code app.community.reviewer-emails}; nobody else can open the queue.
 */
@Service
@Transactional
public class ReviewService {

    public enum Action { RESTORE, REMOVE }

    public record QueueItem(String type, Long id, Long postId, String title, String body, String authorName,
                            DealStatus status, long reports, String reason, Instant createdAt) {
    }

    private static final List<DealStatus> NEEDS_REVIEW = List.of(DealStatus.UNDER_REVIEW, DealStatus.REMOVED);

    private final DealService deals;
    private final DealPostRepository posts;
    private final DealCommentRepository comments;
    private final DealReportRepository reports;
    private final DealCommentReportRepository commentReports;
    private final ModerationDecisionRepository decisions;
    private final Set<String> reviewers;
    private final Clock clock = Clock.systemUTC();

    public ReviewService(DealService deals, DealPostRepository posts, DealCommentRepository comments,
                         DealReportRepository reports, DealCommentReportRepository commentReports,
                         ModerationDecisionRepository decisions,
                         @Value("${app.community.reviewer-emails:}") String reviewerEmails) {
        this.deals = deals;
        this.posts = posts;
        this.comments = comments;
        this.reports = reports;
        this.commentReports = commentReports;
        this.decisions = decisions;
        this.reviewers = Arrays.stream(reviewerEmails.split(","))
                .map(s -> s.trim().toLowerCase(Locale.ROOT)).filter(s -> !s.isEmpty()).collect(Collectors.toSet());
    }

    @Transactional(readOnly = true)
    public boolean isReviewer(String email) {
        return email != null && reviewers.contains(email.trim().toLowerCase(Locale.ROOT));
    }

    /** Newest first: everything held, removed or hidden by reports. */
    @Transactional(readOnly = true)
    public List<QueueItem> queue(String email) {
        requireReviewer(email);
        List<DealPost> heldPosts = posts.findByStatusInOrderByCreatedAtDesc(NEEDS_REVIEW);
        List<DealComment> heldComments = comments.findByStatusInOrderByCreatedAtDesc(NEEDS_REVIEW);
        var people = deals.authors(Stream.concat(heldPosts.stream().map(DealPost::getAuthorId),
                heldComments.stream().map(DealComment::getAuthorId)).collect(Collectors.toSet()));
        List<QueueItem> items = new ArrayList<>();
        for (DealPost p : heldPosts) {
            items.add(new QueueItem("POST", p.getId(), p.getId(), p.getTitle(), p.getBody(),
                    DealService.firstName(people.get(p.getAuthorId())), p.getStatus(), reports.countByPostId(p.getId()),
                    reason(ModerationDecision.TargetType.POST, p.getId()), p.getCreatedAt()));
        }
        for (DealComment c : heldComments) {
            items.add(new QueueItem("COMMENT", c.getId(), c.getPostId(), null, c.getBody(),
                    DealService.firstName(people.get(c.getAuthorId())), c.getStatus(), commentReports.countByCommentId(c.getId()),
                    reason(ModerationDecision.TargetType.COMMENT, c.getId()), c.getCreatedAt()));
        }
        items.sort(Comparator.comparing(QueueItem::createdAt).reversed());
        return items;
    }

    /** Restore puts the item back in feeds and clears its reports; remove keeps it hidden. Both are logged. */
    public void decidePost(Long id, Action action, String email) {
        UserModel reviewer = requireReviewer(email);
        DealPost p = posts.findById(id).orElseThrow(() -> ApiException.notFound("Deal not found"));
        p.setStatus(action == Action.RESTORE ? DealStatus.VISIBLE : DealStatus.REMOVED);
        posts.saveAndFlush(p);
        if (action == Action.RESTORE) {
            reports.deleteByPostIdIn(List.of(id));
        }
        log(ModerationDecision.TargetType.POST, id, action, reviewer);
    }

    public void decideComment(Long id, Action action, String email) {
        UserModel reviewer = requireReviewer(email);
        DealComment c = comments.findById(id).orElseThrow(() -> ApiException.notFound("Reply not found"));
        deals.setStatus(c, action == Action.RESTORE ? DealStatus.VISIBLE : DealStatus.REMOVED);
        if (action == Action.RESTORE) {
            commentReports.deleteByCommentIdIn(List.of(id));
        }
        log(ModerationDecision.TargetType.COMMENT, id, action, reviewer);
    }

    private void log(ModerationDecision.TargetType type, Long id, Action action, UserModel reviewer) {
        ModerationDecision d = new ModerationDecision();
        d.setTargetType(type);
        d.setTargetId(id);
        d.setVerdict(action == Action.RESTORE ? ModerationVerdict.ALLOW : ModerationVerdict.REMOVE);
        d.setRule("none");
        d.setReason(action == Action.RESTORE ? "Restored by a reviewer" : "Removed by a reviewer");
        d.setReviewerId(reviewer.getId());
        d.setCreatedAt(Instant.now(clock));
        decisions.save(d);
    }

    private String reason(ModerationDecision.TargetType type, Long id) {
        return decisions.findFirstByTargetTypeAndTargetIdOrderByCreatedAtDescIdDesc(type, id)
                .map(d -> d.getReason() == null || d.getReason().isBlank() ? d.getVerdict().name() : d.getReason())
                .orElse("Reported by people");
    }

    private UserModel requireReviewer(String email) {
        UserModel me = deals.requireUser(email);
        if (!isReviewer(me.getEmail())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Only reviewers can do that.");
        }
        return me;
    }
}
