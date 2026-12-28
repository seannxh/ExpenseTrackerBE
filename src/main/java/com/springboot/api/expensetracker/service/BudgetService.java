package com.springboot.api.expensetracker.service;

import com.springboot.api.expensetracker.dto.BudgetDto;
import com.springboot.api.expensetracker.exception.ApiException;
import com.springboot.api.expensetracker.model.Budget;
import com.springboot.api.expensetracker.repository.BudgetRepository;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/** Monthly spending limits per category. */
@Service
@Transactional
public class BudgetService {

    private final BudgetRepository budgets;
    private final UserRepository users;

    public BudgetService(BudgetRepository budgets, UserRepository users) {
        this.budgets = budgets;
        this.users = users;
    }

    @Transactional(readOnly = true)
    public List<BudgetDto> list(String email) {
        return listFor(userId(email));
    }

    /** Creates or replaces the category's budget; an amount of 0 removes it. Returns the full list. */
    public List<BudgetDto> set(BudgetDto request, String email) {
        Long userId = userId(email);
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

    private Long userId(String email) {
        return users.findByEmailIgnoreCase(email)
                .orElseThrow(() -> ApiException.unauthorized("User no longer exists")).getId();
    }
}
