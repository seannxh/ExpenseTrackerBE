package com.springboot.api.expensetracker.progress;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface GoalRepository extends JpaRepository<Goal, Long> {

    List<Goal> findByUserIdOrderByCreatedAtAscIdAsc(Long userId);

    Optional<Goal> findByIdAndUserId(Long id, Long userId);

    long countByUserIdAndAchievedAtIsNotNull(Long userId);
}
