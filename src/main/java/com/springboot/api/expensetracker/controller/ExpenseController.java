package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.*;
import com.springboot.api.expensetracker.service.ExpenseService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/expenses")
public class ExpenseController {

    private final ExpenseService expenseService;

    public ExpenseController(ExpenseService expenseService) {
        this.expenseService = expenseService;
    }

    /**
     * Without page/size: a plain JSON array (the original contract).
     * With page and/or size: {content,page,size,totalElements,totalPages,first,last}.
     */
    @GetMapping("/myexpense")
    public ResponseEntity<?> getUserExpenses(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            Authentication authentication) {
        ExpenseFilter filter = new ExpenseFilter(startDate, endDate, sort, search, category);
        if (page == null && size == null) {
            return ResponseEntity.ok(expenseService.getUserExpenses(filter, authentication.getName()));
        }
        return ResponseEntity.ok(PageResponse.from(expenseService.getUserExpensesPage(
                filter, page == null ? 0 : page, size == null ? 20 : size, authentication.getName())));
    }

    /** How many rows the same filters match and what they add up to, for a paged list's header. */
    @GetMapping("/myexpense/totals")
    public ExpenseTotals totals(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            Authentication authentication) {
        return expenseService.totals(new ExpenseFilter(startDate, endDate, null, search, category), authentication.getName());
    }

    @GetMapping("/summary-by-category")
    public List<CategoryTotal> summaryByCategory(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Authentication authentication) {
        return expenseService.summaryByCategory(startDate, endDate, authentication.getName());
    }

    @GetMapping("/dashboard")
    public DashboardSummary dashboard(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            Authentication authentication) {
        return expenseService.dashboard(startDate, endDate, authentication.getName());
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate endDate,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String category,
            Authentication authentication) {
        String csv = expenseService.exportCsv(new ExpenseFilter(startDate, endDate, sort, search, category),
                authentication.getName());
        // UTF-8 BOM so Excel detects the encoding.
        byte[] body = ("﻿" + csv).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("expenses.csv").build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(body);
    }

    @GetMapping("/{id}")
    public ExpenseResponse getExpenseById(@PathVariable Long id, Authentication auth) {
        return expenseService.getExpense(id, auth.getName());
    }

    @PostMapping("/create")
    public ResponseEntity<ExpenseResponse> createExpense(@Valid @RequestBody ExpenseRequest expense,
                                                         Authentication authentication) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(expenseService.createExpense(expense, authentication.getName()));
    }

    /** Rows from a bank statement. The response lists what was added so the client can undo it. */
    @PostMapping("/import")
    public ImportResult importExpenses(@Valid @RequestBody ImportRequest request, Authentication authentication) {
        return expenseService.importExpenses(request.expenses(), authentication.getName());
    }

    @PutMapping("/{id}")
    public ExpenseResponse updateExpense(@PathVariable Long id, @Valid @RequestBody ExpenseRequest updatedExpense,
                                         Authentication authentication) {
        return expenseService.updateExpense(id, updatedExpense, authentication.getName());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteExpense(@PathVariable Long id, Authentication authentication) {
        expenseService.deleteExpense(id, authentication.getName());
        // Kept as plain text for backward compatibility with the original endpoint.
        return ResponseEntity.ok("Expense deleted");
    }
}
