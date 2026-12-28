package com.springboot.api.expensetracker.repository;

import com.springboot.api.expensetracker.model.Budget;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface BudgetRepository extends JpaRepository<Budget, Long> {
    List<Budget> findByUserIdOrderByCategory(Long userId);

    Optional<Budget> findByUserIdAndCategory(Long userId, String category);

    @Transactional
    void deleteByUserId(Long userId);
}
