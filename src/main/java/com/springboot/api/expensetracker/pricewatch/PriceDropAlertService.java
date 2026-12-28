package com.springboot.api.expensetracker.pricewatch;

import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.UserModel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.NumberFormat;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Once a day, emails each user about watched purchases that need a look: a price drop they can still claim, or a
 * claim deadline a few days away. One email per user per day at most, and the same drop or deadline is never emailed
 * twice. Only addresses the user has proven they own get these emails.
 */
@Service
public class PriceDropAlertService {

    private static final Logger log = LoggerFactory.getLogger(PriceDropAlertService.class);
    /** Enough time to get to the store or the help chat. */
    static final int REMIND_DAYS_AHEAD = 3;
    /** Smaller drops aren't worth a trip to customer service. */
    static final BigDecimal MIN_DROP = new BigDecimal("5.00");
    static final BigDecimal MIN_DROP_SHARE = new BigDecimal("0.05");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US);

    private final WatchedItemRepository items;
    private final EmailSender mailer;
    private final ZoneId zone;
    private final String appUrl;

    public PriceDropAlertService(WatchedItemRepository items, EmailSender mailer,
                                 @Value("${app.alerts.zone:America/Chicago}") String zone,
                                 @Value("${app.frontend.url}") String appUrl) {
        this.items = items;
        this.mailer = mailer;
        this.zone = ZoneId.of(zone);
        this.appUrl = appUrl;
    }

    /** One line of an email: a drop to claim, or a deadline to check the price before. */
    record Due(WatchedItem item, WatchedItemResponse status, boolean drop) {
    }

    @Scheduled(cron = "${app.price-watch.cron:0 15 9 * * *}", zone = "${app.alerts.zone:America/Chicago}")
    public void sendDaily() {
        int emails = sendDueAlerts(LocalDate.now(Clock.system(zone)));
        log.info("price drop alerts sent={}", emails);
    }

    /** Sends every email due on the given day. Returns how many went out. */
    @Transactional
    public int sendDueAlerts(LocalDate today) {
        Map<UserModel, List<Due>> byUser = new LinkedHashMap<>();
        for (WatchedItem item : items.findStillClaimable(today)) {
            due(item, today).ifPresent(d -> byUser.computeIfAbsent(item.getUser(), u -> new ArrayList<>()).add(d));
        }
        int emails = 0;
        for (Map.Entry<UserModel, List<Due>> entry : byUser.entrySet()) {
            UserModel user = entry.getKey();
            if (!user.hasVerifiedEmail()) {
                continue;
            }
            List<Due> due = entry.getValue();
            try {
                mailer.send(user.getEmail(), subject(due, today), email(user, due, today));
                due.forEach(d -> markSent(d));
                emails++;
            } catch (RuntimeException e) { // one bad mailbox shouldn't stop everyone else's emails
                log.warn("price drop alert failed user={}", user.getId(), e);
            }
        }
        return emails;
    }

    static Optional<Due> due(WatchedItem item, LocalDate today) {
        WatchedItemResponse status = WatchedItemService.toResponse(item, today);
        if (status.claimBy() == null) {
            return Optional.empty();
        }
        boolean bigEnough = status.savings().compareTo(MIN_DROP.max(item.getPricePaid().multiply(MIN_DROP_SHARE))) >= 0;
        boolean newLow = item.getDropEmailedPrice() == null
                || item.getLowestSeenPrice().compareTo(item.getDropEmailedPrice()) < 0;
        if (status.claimable() && bigEnough && newLow) {
            return Optional.of(new Due(item, status, true));
        }
        boolean soon = ChronoUnit.DAYS.between(today, status.claimBy()) <= REMIND_DAYS_AHEAD;
        if (soon && !status.claimBy().equals(item.getReminderSentFor())) {
            return Optional.of(new Due(item, status, false));
        }
        return Optional.empty();
    }

    private static void markSent(Due d) {
        if (d.drop()) {
            d.item().setDropEmailedPrice(d.item().getLowestSeenPrice());
        }
        // A drop email names the deadline too, so it counts as that deadline's reminder when it's this close.
        d.item().setReminderSentFor(d.status().claimBy());
    }

    static String subject(List<Due> due, LocalDate today) {
        if (due.size() > 1) {
            return due.size() + " of your purchases need a look";
        }
        Due d = due.get(0);
        String name = d.item().getName();
        if (d.drop()) {
            return name + " dropped " + money(d.status().savings()) + ": claim it by " + DAY.format(d.status().claimBy());
        }
        long days = ChronoUnit.DAYS.between(today, d.status().claimBy());
        String when = days == 0 ? "Today is the last day" : days == 1 ? "1 day left" : days + " days left";
        return when + " to check the price on " + name;
    }

    BrandedEmail.Rendered email(UserModel user, List<Due> due, LocalDate today) {
        String name = user.getName() == null || user.getName().isBlank() ? "there" : user.getName().trim().split("\\s+")[0];
        boolean anyDrop = due.stream().anyMatch(Due::drop);
        BigDecimal back = due.stream().filter(Due::drop).map(d -> d.status().savings()).reduce(BigDecimal.ZERO, BigDecimal::add);
        BrandedEmail email = BrandedEmail.builder()
                .preheader(subject(due, today) + ".")
                .heading(anyDrop ? "You could get " + money(back) + " back" : "A refund window closes soon")
                .paragraph("Hi " + name + ",")
                .paragraph(anyDrop
                        ? "A price dropped on something you bought, and the store still gives money back for it."
                        : "The store stops giving money back on a lower price soon. Check today's price before then.");
        for (Due d : due) {
            WatchedItem item = d.item();
            email.row(item.getName(),
                    d.status().savings().signum() > 0 ? money(d.status().savings()) + " back" : "Paid " + money(item.getPricePaid()),
                    howToClaim(d.status(), item.getStore()));
        }
        if (due.stream().filter(Due::drop).count() > 1) {
            email.total(money(back) + " back");
        }
        return email
                .closing(anyDrop ? "Have your receipt or order number ready when you ask."
                        : "If it's cheaper now, you can still get the difference.")
                .button("Open Ledgerly", appUrl)
                .footer("You get these emails because you're watching these purchases in Ledgerly. "
                        + "Stop watching an item to stop its emails.")
                .build();
    }

    private static String howToClaim(WatchedItemResponse status, String store) {
        String by = DAY.format(status.claimBy());
        return "PRICE_ADJUST".equals(status.claimHow())
                ? "Ask " + store + " for the difference by " + by
                : "Return it to " + store + " and buy it again by " + by;
    }

    static String money(BigDecimal amount) {
        return NumberFormat.getCurrencyInstance(Locale.US).format(amount.setScale(2, RoundingMode.HALF_UP));
    }
}
