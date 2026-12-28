package com.springboot.api.expensetracker.pricewatch;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface WatchedItemRepository extends JpaRepository<WatchedItem, Long> {
    List<WatchedItem> findByUserIdOrderByPurchasedOnDescIdDesc(Long userId);

    Optional<WatchedItem> findByIdAndUserId(Long id, Long userId);
}
