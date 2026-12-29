package com.springboot.api.expensetracker.progress;

import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Money;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Service
public class ProgressService {

    static final ZoneId ZONE = ZoneId.of("America/Chicago");

    /** Points where each level starts. */
    static final int[] LEVEL_AT = {0, 150, 400, 800, 1500, 3000};
    static final String[] LEVEL_NAMES = {"Seedling", "Saver", "Stacker", "Builder", "Wealth Builder", "Money Master"};

    private final UserRepository users;
    private final ExpenseRepository expenses;
    private final GoalRepository goals;
    private final Clock clock;

    @org.springframework.beans.factory.annotation.Autowired
    public ProgressService(UserRepository users, ExpenseRepository expenses, GoalRepository goals) {
        this(users, expenses, goals, Clock.system(ZONE));
    }

    ProgressService(UserRepository users, ExpenseRepository expenses, GoalRepository goals, Clock clock) {
        this.users = users;
        this.expenses = expenses;
        this.goals = goals;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public ProgressResponse progress(String email) {
        return progressOf(requireUser(email));
    }

    @Transactional(readOnly = true)
    public ProgressResponse progressOf(UserModel user) {
        YearMonth now = YearMonth.now(clock);
        LocalDate today = LocalDate.now(clock);
        BigDecimal income = income(user, now.atDay(1), today);
        BigDecimal spending = spending(user, now.atDay(1), today);
        BigDecimal saved = income.subtract(spending);
        Integer percent = income.signum() > 0
                ? saved.multiply(BigDecimal.valueOf(100)).divide(income, 0, RoundingMode.HALF_UP).intValue() : null;

        BigDecimal paceTotal = Money.ZERO;
        int streak = 0;
        boolean streakOpen = true;
        int bestPercent = percent == null ? 0 : percent;
        for (int back = 1; back <= 12; back++) {
            YearMonth m = now.minusMonths(back);
            BigDecimal in = income(user, m.atDay(1), m.atEndOfMonth());
            BigDecimal out = spending(user, m.atDay(1), m.atEndOfMonth());
            BigDecimal kept = in.subtract(out);
            if (back <= 3) paceTotal = paceTotal.add(kept);
            if (streakOpen && in.signum() > 0 && kept.signum() > 0) streak++;
            else streakOpen = false;
            if (in.signum() > 0) {
                bestPercent = Math.max(bestPercent, kept.multiply(BigDecimal.valueOf(100)).divide(in, 0, RoundingMode.HALF_UP).intValue());
            }
        }
        BigDecimal pace = paceTotal.divide(BigDecimal.valueOf(3), 2, RoundingMode.HALF_UP);
        long hit = goals.countByUserIdAndAchievedAtIsNotNull(user.getId());

        int points = streak * 100 + (int) hit * 150 + Math.max(0, Math.min(percent == null ? 0 : percent, 50)) * 3;
        return new ProgressResponse(income, spending, saved, percent, pace, streak, hit, points, levelFor(points),
                badges(streak, hit, bestPercent, !goals.findByUserIdOrderByCreatedAtAscIdAsc(user.getId()).isEmpty()));
    }

    static ProgressResponse.Level levelFor(int points) {
        int i = 0;
        while (i + 1 < LEVEL_AT.length && points >= LEVEL_AT[i + 1]) i++;
        return new ProgressResponse.Level(i + 1, LEVEL_NAMES[i], i + 1 < LEVEL_AT.length ? LEVEL_AT[i + 1] : null);
    }

    static List<ProgressResponse.Badge> badges(int streak, long goalsHit, int bestPercent, boolean hasGoal) {
        List<ProgressResponse.Badge> out = new ArrayList<>();
        if (hasGoal) out.add(new ProgressResponse.Badge("dreamer", "Dreamer", "Set a savings goal"));
        if (streak >= 1) out.add(new ProgressResponse.Badge("in-the-green", "In the green", "Saved money last month"));
        if (streak >= 3) out.add(new ProgressResponse.Badge("streak-3", "3-month streak", "Saved three months in a row"));
        if (streak >= 6) out.add(new ProgressResponse.Badge("streak-6", "6-month streak", "Saved six months in a row"));
        if (bestPercent >= 20) out.add(new ProgressResponse.Badge("twenty", "20% club", "Saved a fifth of a month's income"));
        if (goalsHit >= 1) out.add(new ProgressResponse.Badge("goal-getter", "Goal getter", "Reached a savings goal"));
        return out;
    }

    // ---------- Goals ----------

    @Transactional(readOnly = true)
    public List<GoalResponse> goals(String email) {
        UserModel user = requireUser(email);
        BigDecimal pace = progressOf(user).monthlyPace();
        return goals.findByUserIdOrderByCreatedAtAscIdAsc(user.getId()).stream().map(g -> view(g, pace)).toList();
    }

    @Transactional
    public GoalResponse create(GoalRequest r, String email) {
        UserModel user = requireUser(email);
        if (goals.findByUserIdOrderByCreatedAtAscIdAsc(user.getId()).size() >= 20) {
            throw ApiException.badRequest("You can have up to 20 goals");
        }
        Goal g = new Goal();
        g.setUserId(user.getId());
        g.setCreatedAt(Instant.now(clock));
        apply(g, r);
        return view(goals.save(g), progressOf(user).monthlyPace());
    }

    @Transactional
    public GoalResponse update(Long id, GoalRequest r, String email) {
        UserModel user = requireUser(email);
        Goal g = goals.findByIdAndUserId(id, user.getId()).orElseThrow(() -> ApiException.notFound("Goal not found"));
        apply(g, r);
        return view(goals.save(g), progressOf(user).monthlyPace());
    }

    @Transactional
    public void delete(Long id, String email) {
        UserModel user = requireUser(email);
        goals.delete(goals.findByIdAndUserId(id, user.getId()).orElseThrow(() -> ApiException.notFound("Goal not found")));
    }

    private void apply(Goal g, GoalRequest r) {
        g.setTitle(r.title().trim());
        g.setTargetAmount(Money.of(r.targetAmount()));
        g.setSavedAmount(r.savedAmount() == null ? Money.ZERO : Money.of(r.savedAmount()));
        g.setImageUrl(r.imageUrl() == null || r.imageUrl().isBlank() ? null : r.imageUrl().trim());
        boolean reached = g.getSavedAmount().compareTo(g.getTargetAmount()) >= 0;
        if (reached && g.getAchievedAt() == null) g.setAchievedAt(Instant.now(clock));
        if (!reached) g.setAchievedAt(null);
    }

    /** Days to go at {@code pace} a month, counting a month as 30 days. */
    static GoalResponse view(Goal g, BigDecimal pace) {
        BigDecimal left = g.getTargetAmount().subtract(g.getSavedAmount());
        int percent = g.getSavedAmount().multiply(BigDecimal.valueOf(100))
                .divide(g.getTargetAmount(), 0, RoundingMode.DOWN).min(BigDecimal.valueOf(100)).intValue();
        Integer days = null;
        if (left.signum() > 0 && pace != null && pace.signum() > 0) {
            days = left.multiply(BigDecimal.valueOf(30)).divide(pace, 0, RoundingMode.CEILING).intValue();
        }
        return new GoalResponse(g.getId(), g.getTitle(), g.getTargetAmount(), g.getSavedAmount(), g.getImageUrl(),
                percent, days, g.getAchievedAt());
    }

    private BigDecimal income(UserModel user, LocalDate start, LocalDate end) {
        BigDecimal logged = Money.of(expenses.sumIncome(user, start, end));
        // Without any income logged, fall back to the take-home pay they set, for a full month only.
        if (logged.signum() == 0 && user.getMonthlyTakeHome() != null && end.equals(YearMonth.from(end).atEndOfMonth())) {
            return Money.of(user.getMonthlyTakeHome());
        }
        return logged;
    }

    private BigDecimal spending(UserModel user, LocalDate start, LocalDate end) {
        return expenses.sumByCategory(user, start, end).stream()
                .map(row -> Money.of((Number) row[1])).reduce(Money.ZERO, BigDecimal::add);
    }

    private UserModel requireUser(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }
}
