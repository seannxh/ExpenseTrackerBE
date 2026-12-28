package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.dto.PageResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Duration;

import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;

/** The deals board. Every endpoint needs a signed-in user. */
@RestController
@RequestMapping("/api/deals")
public class DealController {

    private final DealService deals;
    private final ReviewService review;

    public DealController(DealService deals, ReviewService review) {
        this.deals = deals;
        this.review = review;
    }

    @GetMapping
    public DealFeedPage feed(@RequestParam(required = false) String sort,
                                               @RequestParam(required = false) String category,
                                               @RequestParam(required = false, defaultValue = "false") boolean video,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               @RequestParam(required = false) String cursor,
                                               Authentication authentication) {
        return deals.feed(sort, category, video, page, size, cursor, authentication.getName());
    }

    /** Deals from people you follow. */
    @GetMapping("/following")
    public DealFeedPage following(@RequestParam(required = false) Integer page,
                                  @RequestParam(required = false) Integer size,
                                  @RequestParam(required = false) String cursor,
                                  Authentication authentication) {
        return deals.following(page, size, cursor, authentication.getName());
    }

    @GetMapping("/saved")
    public DealFeedPage saved(@RequestParam(required = false) Integer page,
                                                @RequestParam(required = false) Integer size,
                                                @RequestParam(required = false) String cursor,
                                                Authentication authentication) {
        return deals.saved(page, size, cursor, authentication.getName());
    }

    @PutMapping("/{id}/save")
    public DealPostResponse save(@PathVariable Long id, @Valid @RequestBody SaveRequest request,
                                 Authentication authentication) {
        return deals.save(id, request.saved(), authentication.getName());
    }

    @GetMapping("/{id}")
    public DealPostResponse get(@PathVariable Long id, Authentication authentication) {
        return deals.get(id, authentication.getName());
    }

    @PostMapping
    public DealPostResponse create(@Valid @RequestBody DealPostRequest request, Authentication authentication) {
        return deals.create(request, authentication.getName());
    }

    @PutMapping("/{id}")
    public DealPostResponse update(@PathVariable Long id, @Valid @RequestBody DealPostRequest request,
                                   Authentication authentication) {
        return deals.update(id, request, authentication.getName());
    }

    @DeleteMapping("/{id}")
    public Map<String, String> delete(@PathVariable Long id, Authentication authentication) {
        deals.delete(id, authentication.getName());
        return Map.of("message", "Deal deleted");
    }

    @PostMapping("/{id}/report")
    public Map<String, String> report(@PathVariable Long id, @Valid @RequestBody ReportRequest request,
                                      Authentication authentication) {
        deals.report(id, request, authentication.getName());
        return Map.of("message", "Thanks, we'll take a look.");
    }

    /** Blocks the post's author. Posts carry no author id, so blocking goes through a post. */
    @PostMapping("/{id}/block-author")
    public Map<String, String> blockAuthor(@PathVariable Long id, Authentication authentication) {
        deals.blockAuthor(id, authentication.getName());
        return Map.of("message", "You won't see their deals anymore.");
    }

    @GetMapping("/blocked")
    public List<BlockedUserResponse> blocked(Authentication authentication) {
        return deals.blocked(authentication.getName());
    }

    @DeleteMapping("/blocked/{blockId}")
    public Map<String, String> unblock(@PathVariable Long blockId, Authentication authentication) {
        deals.unblock(blockId, authentication.getName());
        return Map.of("message", "Unblocked");
    }

    @PutMapping("/{id}/vote")
    public DealPostResponse vote(@PathVariable Long id, @Valid @RequestBody VoteRequest request,
                                 Authentication authentication) {
        return deals.vote(id, request.value(), authentication.getName());
    }

    // ---- photos

    @PostMapping(value = "/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public DealPostResponse setImage(@PathVariable Long id, @RequestParam("image") MultipartFile image,
                                     Authentication authentication) throws IOException {
        return deals.setImage(id, image.getBytes(), authentication.getName());
    }

    @DeleteMapping("/{id}/image")
    public Map<String, String> removeImage(@PathVariable Long id, Authentication authentication) {
        deals.removeImage(id, authentication.getName());
        return Map.of("message", "Photo removed");
    }

    /** Needs the same sign-in as the feed, so the app fetches it with its token and shows it as a blob. */
    @GetMapping("/{id}/image")
    public ResponseEntity<byte[]> image(@PathVariable Long id, Authentication authentication) {
        DealImage img = deals.image(id, authentication.getName());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(img.getContentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(1)).cachePrivate())
                .header("X-Content-Type-Options", "nosniff")
                .body(img.getData());
    }

    // ---- replies

    @GetMapping("/{id}/comments")
    public List<CommentResponse> comments(@PathVariable Long id, Authentication authentication) {
        return deals.comments(id, authentication.getName());
    }

    @PostMapping("/{id}/comments")
    public CommentResponse addComment(@PathVariable Long id, @Valid @RequestBody CommentRequest request,
                                      Authentication authentication) {
        return deals.addComment(id, request, authentication.getName());
    }

    @DeleteMapping("/comments/{commentId}")
    public Map<String, String> deleteComment(@PathVariable Long commentId, Authentication authentication) {
        deals.deleteComment(commentId, authentication.getName());
        return Map.of("message", "Reply deleted");
    }

    @PostMapping("/comments/{commentId}/report")
    public Map<String, String> reportComment(@PathVariable Long commentId, @Valid @RequestBody ReportRequest request,
                                             Authentication authentication) {
        deals.reportComment(commentId, request, authentication.getName());
        return Map.of("message", "Thanks, we'll take a look.");
    }

    @PostMapping("/comments/{commentId}/block-author")
    public Map<String, String> blockCommentAuthor(@PathVariable Long commentId, Authentication authentication) {
        deals.blockCommentAuthor(commentId, authentication.getName());
        return Map.of("message", "You won't see their deals or replies anymore.");
    }

    // ---- review queue (reviewers only)

    @GetMapping("/review/access")
    public Map<String, Boolean> reviewAccess(Authentication authentication) {
        return Map.of("reviewer", review.isReviewer(authentication.getName()));
    }

    @GetMapping("/review/queue")
    public List<ReviewService.QueueItem> queue(Authentication authentication) {
        return review.queue(authentication.getName());
    }

    @PostMapping("/review/posts/{id}")
    public Map<String, String> decidePost(@PathVariable Long id, @Valid @RequestBody ReviewDecisionRequest request,
                                          Authentication authentication) {
        review.decidePost(id, request.action(), authentication.getName());
        return Map.of("message", "Saved");
    }

    @PostMapping("/review/comments/{id}")
    public Map<String, String> decideComment(@PathVariable Long id, @Valid @RequestBody ReviewDecisionRequest request,
                                             Authentication authentication) {
        review.decideComment(id, request.action(), authentication.getName());
        return Map.of("message", "Saved");
    }
}
