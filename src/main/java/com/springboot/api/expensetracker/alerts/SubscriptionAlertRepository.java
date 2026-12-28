package com.springboot.api.expensetracker.alerts;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;

public interface SubscriptionAlertRepository extends JpaRepository<SubscriptionAlert, Long> {
    boolean existsByUserIdAndSubscriptionKeyAndChargeDate(Long userId, String subscriptionKey, LocalDate chargeDate);
}
