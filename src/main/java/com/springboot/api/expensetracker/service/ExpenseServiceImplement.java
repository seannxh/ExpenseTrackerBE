package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.*;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.EntryKind;
import com.springboot.api.expensetracker.model.ExpenseModel;
import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.repository.ExpenseRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.security.TokenHasher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@Transactional
public class ExpenseServiceImplement implements ExpenseService {

    static final int MAX_RANGE_DAYS = 3660;

    /** Canonical category names. Shared with the AI agent so drafts follow the same rules as saves. */
    public static final Set<String> ALLOWED_CATEGORIES = Set.of(
            "Food", "Rent", "Utilities", "Entertainment", "Transport", "Healthcare", "Savings", "Other",
            "Groceries", "Dining Out", "Gas", "Public Transit", "Internet", "Phone", "Insurance",
            "Credit Card Payment", "Student Loan", "Mortgage", "Childcare", "Clothing", "Personal Care",
            "Subscriptions", "Travel", "Gym", "Pets", "Gifts", "Charity", "Taxes", "Home Maintenance",
            "Car Maintenance", "Education", "Investments", "Emergency Fund");

    /** Where money received came from. Kept apart from spending categories so budgets never mix the two. */
    public static final Set<String> INCOME_CATEGORIES = Set.of(
            "Paycheck", "Side Income", "Interest", "Gift Received", "Other Income");

    private final ExpenseRepository expenseRepository;
    private final UserRepository userRepository;

    public ExpenseServiceImplement(ExpenseRepository expenseRepository, UserRepository userRepository) {
        this.expenseRepository = expenseRepository;
        this.userRepository = userRepository;
    }

    @Override
    public ExpenseResponse createExpense(ExpenseRequest request, String email) {
        UserModel user = requireUser(email);
        ExpenseModel expense = new ExpenseModel();
        apply(expense, request);
        expense.setUser(user);
        return ExpenseResponse.from(expenseRepository.save(expense));
    }

    @Override
    public ImportResult importExpenses(List<ExpenseRequest> rows, String email) {
        UserModel user = requireUser(email);
        LocalDate first = rows.stream().map(ExpenseRequest::date).min(Comparator.naturalOrder()).orElseThrow();
        LocalDate last = rows.stream().map(ExpenseRequest::date).max(Comparator.naturalOrder()).orElseThrow();

        // Counted, not just present: two identical coffees on one day are two real expenses.
        Map<String, Integer> existing = new HashMap<>();
        for (ExpenseModel e : expenseRepository.findAll(spec(user, new ExpenseFilter(first, last, null, null)))) {
            existing.merge(importKey(e.getKind(), e.getDate(), e.getAmount(), e.getTitle()), 1, Integer::sum);
        }
        List<ExpenseModel> added = new ArrayList<>();
        for (ExpenseRequest row : rows) {
            String key = importKey(row.kindOrDefault(), row.date(), row.amount(), row.title());
            int left = existing.getOrDefault(key, 0);
            if (left > 0) {
                existing.put(key, left - 1);
                continue;
            }
            ExpenseModel expense = new ExpenseModel();
            apply(expense, row);
            expense.setUser(user);
            added.add(expense);
        }
        return new ImportResult(expenseRepository.saveAll(added).stream().map(ExpenseResponse::from).toList(),
                rows.size() - added.size());
    }

    private static String importKey(EntryKind kind, LocalDate date, Double amount, String title) {
        return kind + "|" + date + "|" + (amount == null ? "" : round(amount)) + "|"
                + (title == null ? "" : title.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    @Transactional(readOnly = true)
    public ExpenseResponse getExpense(Long id, String email) {
        return ExpenseResponse.from(findOwned(id, requireUser(email)));
    }

    @Override
    public ExpenseResponse updateExpense(Long id, ExpenseRequest request, String email) {
        ExpenseModel existing = findOwned(id, requireUser(email));
        apply(existing, request);
        return ExpenseResponse.from(expenseRepository.save(existing));
    }

    @Override
    public void deleteExpense(Long id, String email) {
        expenseRepository.delete(findOwned(id, requireUser(email)));
    }

    @Override
    @Transactional(readOnly = true)
    public List<ExpenseResponse> getUserExpenses(ExpenseFilter filter, String email) {
        UserModel user = requireUser(email);
        return expenseRepository.findAll(spec(user, filter), sortOf(filter)).stream()
                .map(ExpenseResponse::from).toList();
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ExpenseResponse> getUserExpensesPage(ExpenseFilter filter, int page, int size, String email) {
        UserModel user = requireUser(email);
        PageRequest pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), sortOf(filter));
        return expenseRepository.findAll(spec(user, filter), pageable).map(ExpenseResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public List<CategoryTotal> summaryByCategory(LocalDate start, LocalDate end, String email) {
        UserModel user = requireUser(email);
        LocalDate s = start == null ? LocalDate.of(1900, 1, 1) : start;
        LocalDate e = end == null ? LocalDate.of(9999, 12, 31) : end;
        return categoryTotals(user, s, e);
    }

    @Override
    @Transactional(readOnly = true)
    public List<Long> expenseIds(LocalDate start, LocalDate end, String category, String email) {
        return expenseRepository.findIds(requireUser(email),
                start == null ? LocalDate.of(1900, 1, 1) : start, end == null ? LocalDate.of(9999, 12, 31) : end,
                category == null ? null : category.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    @Transactional(readOnly = true)
    public DashboardSummary dashboard(LocalDate start, LocalDate end, String email) {
        UserModel user = requireUser(email);
        if ((start == null) != (end == null)) {
            throw ApiException.badRequest("Provide both startDate and endDate, or neither for the current month");
        }
        if (start == null) {
            YearMonth now = YearMonth.now();
            start = now.atDay(1);
            end = now.atEndOfMonth();
        }
        if (end.isBefore(start)) {
            throw ApiException.badRequest("endDate must not be before startDate");
        }
        long days = ChronoUnit.DAYS.between(start, end) + 1;
        if (days > MAX_RANGE_DAYS) {
            throw ApiException.badRequest("Date range is too large (max " + MAX_RANGE_DAYS + " days)");
        }

        List<CategoryTotal> categories = categoryTotals(user, start, end);
        double total = round(categories.stream().mapToDouble(CategoryTotal::total).sum());
        long count = expenseRepository.countExpenses(user, start, end);

        final double grandTotal = total;
        List<DashboardSummary.CategoryTotal> byCategory = categories.stream()
                .map(c -> new DashboardSummary.CategoryTotal(c.category(), c.total(),
                        grandTotal == 0 ? 0 : round(c.total() / grandTotal * 100)))
                .toList();

        LocalDate prevEnd = start.minusDays(1);
        LocalDate prevStart = prevEnd.minusDays(days - 1);
        double prevTotal = round(categoryTotals(user, prevStart, prevEnd).stream()
                .mapToDouble(CategoryTotal::total).sum());
        double change = round(total - prevTotal);
        Double changePercent = prevTotal == 0 ? null : round(change / prevTotal * 100);

        return new DashboardSummary(start, end, total, count, count == 0 ? 0 : round(total / count),
                byCategory, monthlyTotals(user, start, end),
                new DashboardSummary.PreviousPeriod(prevStart, prevEnd, prevTotal, change, changePercent),
                round(expenseRepository.sumIncome(user, start, end)));
    }

    @Override
    @Transactional(readOnly = true)
    public String exportCsv(ExpenseFilter filter, String email) {
        List<ExpenseResponse> rows = getUserExpenses(filter, email);
        StringBuilder csv = new StringBuilder("Date,Title,Category,Amount\r\n");
        for (ExpenseResponse r : rows) {
            csv.append(r.date()).append(',')
                    .append(csvCell(r.title())).append(',')
                    .append(csvCell(r.category())).append(',')
                    // Money in (refunds, income) is written as negative amounts, the way bank statements show it.
                    .append(r.amount() == null ? "" : BigDecimal.valueOf(r.kind().isMoneyIn() ? -r.amount() : r.amount())
                            .setScale(2, RoundingMode.HALF_UP))
                    .append("\r\n");
        }
        return csv.toString();
    }

    /** Quotes the cell and neutralises spreadsheet formulas (leading = + - @) to prevent CSV injection. */
    static String csvCell(String value) {
        if (value == null) {
            return "";
        }
        String v = value;
        if (!v.isEmpty() && "=+-@\t\r".indexOf(v.charAt(0)) >= 0) {
            v = "'" + v;
        }
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    // ---- helpers ----

    private List<CategoryTotal> categoryTotals(UserModel user, LocalDate start, LocalDate end) {
        return expenseRepository.sumByCategory(user, start, end).stream()
                .map(r -> new CategoryTotal(r[0] == null ? "Uncategorized" : r[0].toString(),
                        round(((Number) r[1]).doubleValue())))
                .toList();
    }

    private List<DashboardSummary.MonthlyTotal> monthlyTotals(UserModel user, LocalDate start, LocalDate end) {
        Map<YearMonth, Double> totals = new HashMap<>();
        for (Object[] r : expenseRepository.sumByMonth(user, start, end)) {
            totals.put(YearMonth.of(((Number) r[0]).intValue(), ((Number) r[1]).intValue()),
                    round(((Number) r[2]).doubleValue()));
        }
        List<DashboardSummary.MonthlyTotal> result = new ArrayList<>();
        for (YearMonth m = YearMonth.from(start); !m.isAfter(YearMonth.from(end)); m = m.plusMonths(1)) {
            result.add(new DashboardSummary.MonthlyTotal(m.toString(), totals.getOrDefault(m, 0.0)));
        }
        return result;
    }

    private Specification<ExpenseModel> spec(UserModel user, ExpenseFilter f) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("user"), user));
            if (f != null) {
                if (f.startDate() != null) {
                    predicates.add(cb.greaterThanOrEqualTo(root.<LocalDate>get("date"), f.startDate()));
                }
                if (f.endDate() != null) {
                    predicates.add(cb.lessThanOrEqualTo(root.<LocalDate>get("date"), f.endDate()));
                }
                if (f.search() != null && !f.search().isBlank()) {
                    String like = "%" + f.search().trim().toLowerCase(Locale.ROOT)
                            .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                    predicates.add(cb.or(
                            cb.like(cb.lower(root.get("title")), like, '\\'),
                            cb.like(cb.lower(root.get("category")), like, '\\')));
                }
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private Sort sortOf(ExpenseFilter f) {
        Sort.Direction dir = f != null && "asc".equalsIgnoreCase(f.sort()) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(dir, "date").and(Sort.by(dir, "id"));
    }

    private void apply(ExpenseModel expense, ExpenseRequest request) {
        expense.setTitle(request.title().trim());
        expense.setAmount(round(request.amount()));
        expense.setDate(request.date());
        if (request.kind() != null) { // an edit that leaves the kind out keeps it
            expense.setKind(request.kind());
        }
        expense.setCategory(expense.getKind() == EntryKind.INCOME
                ? formatAndValidateIncomeCategory(request.category())
                : formatAndValidateCategory(request.category()));
    }

    /**
     * Normalises messy input such as "  fOOD " to the canonical name and rejects unknown categories.
     * Public and static so the AI agent can validate a drafted expense with the exact same rules.
     */
    public static String formatAndValidateCategory(String raw) {
        String formatted = titleCase(raw);
        if (!ALLOWED_CATEGORIES.contains(formatted)) {
            throw ApiException.badRequest("Invalid category: " + formatted);
        }
        return formatted;
    }

    /** Same clean-up as spending categories, checked against where income can come from. */
    public static String formatAndValidateIncomeCategory(String raw) {
        String formatted = titleCase(raw);
        if (!INCOME_CATEGORIES.contains(formatted)) {
            throw ApiException.badRequest("Invalid income source: " + formatted);
        }
        return formatted;
    }

    private static String titleCase(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            throw ApiException.badRequest("Category cannot be empty.");
        }
        StringBuilder sb = new StringBuilder();
        for (String w : raw.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.toString();
    }

    private ExpenseModel findOwned(Long id, UserModel user) {
        return expenseRepository.findByIdAndUser(id, user)
                .orElseThrow(() -> ApiException.notFound("Expense not found"));
    }

    private UserModel requireUser(String email) {
        return userRepository.findByEmailIgnoreCase(TokenHasher.normalizeEmail(email))
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists"));
    }

    private static double round(double v) {
        return BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
