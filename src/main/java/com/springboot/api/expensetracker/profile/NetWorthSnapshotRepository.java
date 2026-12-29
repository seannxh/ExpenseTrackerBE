package com.springboot.api.expensetracker.profile;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface NetWorthSnapshotRepository extends JpaRepository<NetWorthSnapshot, Long> {
    Optional<NetWorthSnapshot> findByUserIdAndTakenOn(Long userId, LocalDate takenOn);

    List<NetWorthSnapshot> findByUserIdAndTakenOnGreaterThanEqualOrderByTakenOnAsc(Long userId, LocalDate from);

    @Transactional
    void deleteByUserId(Long userId);
}
