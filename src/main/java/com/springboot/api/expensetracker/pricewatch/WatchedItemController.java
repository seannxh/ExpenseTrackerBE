package com.springboot.api.expensetracker.pricewatch;

import com.springboot.api.expensetracker.service.UserClock;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/** Purchases being watched for a price drop. timezone (an IANA name) decides which day "today" is for deadlines. */
@RestController
@RequestMapping("/api/watched-items")
public class WatchedItemController {

    private final WatchedItemService service;

    public WatchedItemController(WatchedItemService service) {
        this.service = service;
    }

    @GetMapping
    public List<WatchedItemResponse> list(@RequestParam(required = false) String timezone, Authentication auth) {
        return service.list(auth.getName(), today(timezone));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public WatchedItemResponse watch(@Valid @RequestBody WatchItemRequest request,
                                     @RequestParam(required = false) String timezone, Authentication auth) {
        return service.watch(request, auth.getName(), today(timezone));
    }

    @PostMapping("/{id}/price")
    public WatchedItemResponse recordPrice(@PathVariable Long id, @Valid @RequestBody SeenPriceRequest request,
                                           @RequestParam(required = false) String timezone, Authentication auth) {
        return service.recordPrice(id, request, auth.getName(), today(timezone));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void stopWatching(@PathVariable Long id, Authentication auth) {
        service.stopWatching(id, auth.getName());
    }

    private static LocalDate today(String timezone) {
        return UserClock.today(timezone, Clock.systemDefaultZone());
    }
}
