package com.springboot.api.expensetracker.controller;

import com.springboot.api.expensetracker.alerts.Subscription;
import com.springboot.api.expensetracker.alerts.SubscriptionAlertService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/alerts")
public class AlertsController {

    private final SubscriptionAlertService alerts;

    public AlertsController(SubscriptionAlertService alerts) {
        this.alerts = alerts;
    }

    /** Subscriptions expected to renew in the next month, soonest first. */
    @GetMapping("/subscriptions")
    public List<Subscription> upcomingSubscriptions(Authentication authentication) {
        return alerts.upcoming(authentication.getName());
    }
}
