package com.springboot.api.expensetracker.profile;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Builds the lookup address only; no call goes to RentCast. */
class RentCastValuationClientTest {

    private static final String BASE = "https://rentcast.example/v1";

    @Test
    void sendsTheHomeTypeTheOwnerPicked() {
        String url = RentCastValuationClient.valueUrl(BASE,
                new HomeValuationClient.Property("1 Test St, Springfield, TX 70000", 3, new BigDecimal("2.5"), 1800, HomeType.TOWNHOUSE));
        assertTrue(url.contains("propertyType=Townhouse"), url);
        assertTrue(url.contains("bedrooms=3"), url);
        assertTrue(url.contains("squareFootage=1800"), url);
    }

    @Test
    void leavesTheHomeTypeOutWhenNoneIsPicked() {
        String url = RentCastValuationClient.valueUrl(BASE,
                new HomeValuationClient.Property("1 Test St, Springfield, TX 70000", null, null, null, null));
        assertFalse(url.contains("propertyType"), "no guessing Single Family: " + url);
        assertFalse(url.contains("squareFootage"), url);
    }
}
