package com.springboot.api.expensetracker.profile;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface NetWorthSnapshotRepository extends JpaRepository<NetWorthSnapshot, Long> {
    Optional<NetWorthSnapshot> findByUserIdAndTakenOn(Long userId, LocalDate takenOn);

    List<NetWorthSnapshot> findByUserIdAndTakenOnGreaterThanEqualOrderByTakenOnAsc(Long userId, LocalDate from);

    /** The last day someone has a point for. */
    interface Latest {
        Long getUserId();

        LocalDate getDay();
    }

    /** Everyone with assets whose last point is from before {@code day}. */
    @Query("select s.userId as userId, max(s.takenOn) as day from NetWorthSnapshot s "
            + "where s.userId in (select a.userId from Asset a) group by s.userId having max(s.takenOn) < :day")
    List<Latest> findLastPointsBefore(LocalDate day);

    @Transactional
    void deleteByUserId(Long userId);
}
