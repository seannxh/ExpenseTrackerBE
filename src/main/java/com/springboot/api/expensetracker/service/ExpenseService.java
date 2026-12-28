package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.*;
import org.springframework.data.domain.Page;

import java.time.LocalDate;
import java.util.List;

public interface ExpenseService {
    ExpenseResponse createExpense(ExpenseRequest request, String email);
    /** Adds statement rows, skipping ones already recorded, so re-importing an overlapping file is harmless. */
    ImportResult importExpenses(List<ExpenseRequest> rows, String email);
    ExpenseResponse getExpense(Long id, String email);
    ExpenseResponse updateExpense(Long id, ExpenseRequest request, String email);
    void deleteExpense(Long id, String email);

    List<ExpenseResponse> getUserExpenses(ExpenseFilter filter, String email);
    Page<ExpenseResponse> getUserExpensesPage(ExpenseFilter filter, int page, int size, String email);
    /** Count and money totals for every row the filter matches, so a paged list can show the whole total. */
    ExpenseTotals totals(ExpenseFilter filter, String email);

    List<CategoryTotal> summaryByCategory(LocalDate start, LocalDate end, String email);
    /** Ids of the matching expenses; any filter may be null. */
    List<Long> expenseIds(LocalDate start, LocalDate end, String category, String email);
    DashboardSummary dashboard(LocalDate start, LocalDate end, String email);

    /** CSV text (header + one row per expense) for the same filters as the list endpoint. */
    String exportCsv(ExpenseFilter filter, String email);
}
