package com.springboot.api.expensetracker.pricewatch;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class StoreRulesTest {

    private static String match(String store) {
        return StoreRules.forStore(store).map(StoreRules.Rule::store).orElse(null);
    }

    @Test
    void matchesHowStoresShowUpOnReceiptsAndBankStatements() {
        assertEquals("Target", match("TARGET T-1234"));
        assertEquals("Target", match("target.com"));
        assertEquals("Best Buy", match("Best Buy #512"));
        assertEquals("Best Buy", match("BESTBUY.COM"));
        assertEquals("Amazon", match("Amazon.com"));
        assertEquals("Walmart", match("WALMART SUPERCENTER"));
    }

    @Test
    void leavesOtherStoresAlone() {
        assertNull(match("Targeted Media"));
        assertNull(match("Best Western"));
        assertNull(match("Corner Shop"));
        assertNull(match("1234"));
        assertNull(match(""));
        assertNull(match(null));
    }
}
