package com.springboot.api.expensetracker.community;

import com.springboot.api.expensetracker.dto.PageResponse;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.List;
import java.util.Map;

/** The deals board. Every endpoint needs a signed-in user. */
@RestController
@RequestMapping("/api/deals")
public class DealController {

    private final DealService deals;

    public DealController(DealService deals) {
        this.deals = deals;
    }

    @GetMapping
    public PageResponse<DealPostResponse> feed(@RequestParam(required = false) String sort,
                                               @RequestParam(required = false) String category,
                                               @RequestParam(required = false) Integer page,
                                               @RequestParam(required = false) Integer size,
                                               Authentication authentication) {
        return deals.feed(sort, category, page, size, authentication.getName());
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
}
