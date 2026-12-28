package com.springboot.api.expensetracker.pricewatch;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface WatchedItemRepository extends JpaRepository<WatchedItem, Long> {
    List<WatchedItem> findByUserIdOrderByPurchasedOnDescIdDesc(Long userId);

    Optional<WatchedItem> findByIdAndUserId(Long id, Long userId);

    /** Items the store may still refund on, grouped by user, with the user loaded for the email. */
    @Query("select w from WatchedItem w join fetch w.user u "
            + "where w.returnBy >= :today or w.priceAdjustBy >= :today order by u.id, w.id")
    List<WatchedItem> findStillClaimable(@Param("today") LocalDate today);
}
