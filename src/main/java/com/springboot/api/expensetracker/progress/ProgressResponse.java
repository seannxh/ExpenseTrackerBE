package com.springboot.api.expensetracker.progress;

import java.math.BigDecimal;
import java.util.List;

/**
 * Saving habits, and the level they earn. Levels come from habits (streaks, share of income saved, goals reached),
 * never from how much money someone has, so anyone can climb.
 *
 * @param percentSaved  share of this month's income not spent; null without income
 * @param monthlyPace   average saved per month over the last three full months
 * @param streakMonths  full months in a row, up to last month, where income beat spending
 */
public record ProgressResponse(BigDecimal monthIncome, BigDecimal monthSpending, BigDecimal monthSaved,
                               Integer percentSaved, BigDecimal monthlyPace, int streakMonths, long goalsHit,
                               int points, Level level, List<Badge> badges) {

    /** @param nextAt points needed for the next level; null at the top */
    public record Level(int number, String name, Integer nextAt) {
    }

    public record Badge(String id, String name, String description) {
    }
}
