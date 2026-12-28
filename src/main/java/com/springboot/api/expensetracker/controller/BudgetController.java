package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.BudgetDto;
import com.springboot.api.expensetracker.service.BudgetService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import java.util.List;

/** Both endpoints return the user's full, current list. */
@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private final BudgetService budgetService;

    public BudgetController(BudgetService budgetService) {
        this.budgetService = budgetService;
    }

    @GetMapping
    public List<BudgetDto> list(Authentication authentication) {
        return budgetService.list(authentication.getName());
    }

    @PutMapping
    public List<BudgetDto> set(@Valid @RequestBody BudgetDto request, Authentication authentication) {
        return budgetService.set(request, authentication.getName());
    }
}
