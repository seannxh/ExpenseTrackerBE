package com.springboot.api.expensetracker.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CategoryValidationTest {

    @Test
    void normalizesSingleWordCategories() {
        assertEquals("Food", ExpenseServiceImplement.formatAndValidateCategory("  food "));
    }

    @Test
    void acceptsMultiWordCategories_inAnyCase() {
        // Previously "dining out" became "Dining out" and was rejected as invalid.
        assertEquals("Dining Out", ExpenseServiceImplement.formatAndValidateCategory("dining out"));
        assertEquals("Credit Card Payment", ExpenseServiceImplement.formatAndValidateCategory("CREDIT  card payment"));
    }

    @Test
    void rejectsEmptyAndUnknownCategories() {
        assertThrows(IllegalArgumentException.class, () -> ExpenseServiceImplement.formatAndValidateCategory(" "));
        assertThrows(IllegalArgumentException.class, () -> ExpenseServiceImplement.formatAndValidateCategory(null));
        assertThrows(IllegalArgumentException.class, () -> ExpenseServiceImplement.formatAndValidateCategory("Lottery"));
    }
}
