package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.dto.BudgetDto;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Budget;
import com.springboot.api.expensetracker.repository.BudgetRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import com.springboot.api.expensetracker.service.ExpenseServiceImplement;
import org.springframework.security.core.Authentication;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.validation.Valid;
import java.util.List;

/** Monthly budgets per category. Both endpoints return the user's full, current list. */
@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private final BudgetRepository budgets;
    private final UserRepository users;

    public BudgetController(BudgetRepository budgets, UserRepository users) {
        this.budgets = budgets;
        this.users = users;
    }

    @GetMapping
    public List<BudgetDto> list(Authentication authentication) {
        return listFor(userId(authentication));
    }

    @PutMapping
    @Transactional
    public List<BudgetDto> set(@Valid @RequestBody BudgetDto request, Authentication authentication) {
        Long userId = userId(authentication);
        String category = ExpenseServiceImplement.formatAndValidateCategory(request.category());
        Budget budget = budgets.findByUserIdAndCategory(userId, category).orElseGet(Budget::new);
        if (request.amount().signum() == 0) {
            if (budget.getId() != null) {
                budgets.delete(budget);
            }
        } else {
            budget.setUserId(userId);
            budget.setCategory(category);
            budget.setAmount(request.amount());
            budgets.save(budget);
        }
        budgets.flush();
        return listFor(userId);
    }

    private List<BudgetDto> listFor(Long userId) {
        return budgets.findByUserIdOrderByCategory(userId).stream()
                .map(b -> new BudgetDto(b.getCategory(), b.getAmount())).toList();
    }

    private Long userId(Authentication authentication) {
        return users.findByEmailIgnoreCase(authentication.getName())
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists")).getId();
    }
}
