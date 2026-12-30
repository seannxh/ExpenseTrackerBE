package com.springboot.api.expensetracker.alerts;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.mail.BrandedEmail;
import com.springboot.api.expensetracker.mail.EmailSender;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Emails a short heads-up a few days before a subscription renews, so people can cancel what they don't use.
 *
 * <p>Runs once a day. Each renewal is emailed once. Only addresses the user has proven they own get these emails, so
 * nobody can sign up someone else's address and have Ledgerly email them.
 */
@Service
public class SubscriptionAlertService {

    private static final Logger log = LoggerFactory.getLogger(SubscriptionAlertService.class);
    /** Enough time to cancel, close enough to still matter. */
    static final int DAYS_AHEAD = 3;
    private static final int PAGE = 200;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE, MMM d", Locale.US);

    private final UserRepository users;
    private final ExpenseRepository expenses;
    private final SubscriptionAlertRepository sent;
    private final EmailSender mailer;
    private final Clock clock;
    private final ZoneId zone;
    private final String appUrl;
    private final boolean emailsOn;

    public SubscriptionAlertService(UserRepository users, ExpenseRepository expenses, SubscriptionAlertRepository sent,
                                    EmailSender mailer,
                                    @Value("${app.alerts.zone:America/Chicago}") String zone,
                                    @Value("${app.frontend.url}") String appUrl,
                                    @Value("${app.alerts.emails-enabled:false}") boolean emailsOn) {
        this.users = users;
        this.expenses = expenses;
        this.sent = sent;
        this.mailer = mailer;
        this.clock = Clock.systemUTC();
        this.zone = ZoneId.of(zone);
        this.appUrl = appUrl;
        this.emailsOn = emailsOn;
    }

    /** What the user can expect in the next month, for the app to show. */
    @Transactional(readOnly = true)
    public List<Subscription> upcoming(String userEmail) {
        UserModel user = users.findByEmailIgnoreCase(TokenHasher.normalizeEmail(userEmail))
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
        return detect(user, today(), 31);
    }

    @Scheduled(cron = "${app.alerts.cron:0 0 9 * * *}", zone = "${app.alerts.zone:America/Chicago}")
    public void sendDaily() {
        if (!emailsOn) {
            return;
        }
        int emails = sendDueAlerts(today());
        log.info("subscription alerts sent={}", emails);
    }

    /** Sends every reminder that is due on the given day. Returns how many emails went out. */
    @Transactional
    public int sendDueAlerts(LocalDate today) {
        int emails = 0;
        Page<UserModel> page;
        int number = 0;
        do {
            page = users.findAll(PageRequest.of(number++, PAGE, Sort.by("id")));
            for (UserModel user : page) {
                if (!user.wantsSubscriptionAlerts() || !user.hasVerifiedEmail()) {
                    continue;
                }
                try {
                    if (alert(user, today)) {
                        emails++;
                    }
                } catch (RuntimeException e) { // one bad mailbox shouldn't stop everyone else's reminders
                    log.warn("subscription alert failed user={}", user.getId(), e);
                }
            }
        } while (page.hasNext());
        return emails;
    }

    private boolean alert(UserModel user, LocalDate today) {
        List<Subscription> due = detect(user, today, DAYS_AHEAD).stream()
                .filter(s -> s.nextCharge().isAfter(today))
                .filter(s -> !sent.existsByUserIdAndSubscriptionKeyAndChargeDate(user.getId(), s.key(), s.nextCharge()))
                .toList();
        if (due.isEmpty()) {
            return false;
        }
        mailer.send(user.getEmail(), subject(due), email(user, due));
        due.forEach(s -> sent.save(new SubscriptionAlert(user.getId(), s.key(), s.nextCharge())));
        return true;
    }

    private List<Subscription> detect(UserModel user, LocalDate today, int withinDays) {
        return SubscriptionDetector.upcoming(
                expenses.findByUserAndDateBetween(user, today.minusDays(SubscriptionDetector.LOOKBACK_DAYS), today),
                today, withinDays);
    }

    static String subject(List<Subscription> due) {
        if (due.size() == 1) {
            Subscription s = due.get(0);
            return s.title() + " renews soon (" + money(s.amount()) + ")";
        }
        return due.size() + " subscriptions renew soon (" + money(Money.sum(due, Subscription::amount)) + ")";
    }

    BrandedEmail.Rendered email(UserModel user, List<Subscription> due) {
        String name = user.getName() == null || user.getName().isBlank() ? "there" : user.getName().trim().split("\\s+")[0];
        boolean one = due.size() == 1;
        Subscription first = due.get(0);
        BrandedEmail email = BrandedEmail.builder()
                .preheader(one ? first.title() + " renews on " + DAY.format(first.nextCharge()) + "."
                        : due.size() + " renewals in the next few days.")
                .heading(one ? "A subscription renews soon" : due.size() + " subscriptions renew soon")
                .paragraph("Hi " + name + ",")
                .paragraph(one
                        ? "Based on your past payments, " + first.title() + " will likely charge you again in the next few days."
                        : "Based on your past payments, these will likely charge you again in the next few days.");
        due.forEach(sub -> email.row(sub.title(), "about " + money(sub.amount()), "Expected " + DAY.format(sub.nextCharge())));
        if (!one) {
            email.total("about " + money(Money.sum(due, Subscription::amount)));
        }
        return email
                .closing(one ? "Still using it? If not, now is a good time to cancel." : "Still using all of them? If not, now is a good time to cancel.")
                .button("Review your spending", appUrl)
                .footer("You get these emails because subscription alerts are on. You can turn them off in Settings.")
                .build();
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(zone));
    }

    private static String money(BigDecimal amount) {
        return "$" + Money.of(amount).toPlainString();
    }
}
