package com.springboot.api.expensetracker.progress;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class ProgressRulesTest {

    @Test
    void levelsClimbWithPointsAndStopAtTheTop() {
        assertEquals("Seedling", ProgressService.levelFor(0).name());
        assertEquals(150, ProgressService.levelFor(0).nextAt());
        assertEquals("Stacker", ProgressService.levelFor(450).name());
        assertEquals("Money Master", ProgressService.levelFor(9999).name());
        assertNull(ProgressService.levelFor(9999).nextAt());
    }

    @Test
    void daysToGoFollowsTheMonthlyPace() {
        Goal g = new Goal();
        g.setTitle("Trip to Korea");
        g.setTargetAmount(new BigDecimal("2000.00"));
        g.setSavedAmount(new BigDecimal("500.00"));
        GoalResponse r = ProgressService.view(g, new BigDecimal("300.00"));
        assertEquals(25, r.percent());
        assertEquals(150, r.daysToGo(), "1500 left at 300 a month is five months");
        assertNull(ProgressService.view(g, BigDecimal.ZERO).daysToGo(), "no date while nothing is being saved");
    }

    @Test
    void badgesRewardHabitsNotBalances() {
        assertTrue(ProgressService.badges(0, 0, 0, false).isEmpty());
        assertEquals(6, ProgressService.badges(6, 1, 25, true).size());
    }
}
