package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.exception.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UsernameRulesTest {

    @Test
    void normalizeDropsTheAtSignAndLowercases() {
        assertEquals("sean_noh", UsernameRules.normalize("  @Sean_Noh "));
        assertEquals("", UsernameRules.normalize(null));
    }

    @Test
    void allowsLettersNumbersAndUnderscoresFrom3To20() {
        assertNull(UsernameRules.problemWith("abc"));
        assertNull(UsernameRules.problemWith("a_1234567890_abcdefg"));
        assertNotNull(UsernameRules.problemWith("ab"));
        assertNotNull(UsernameRules.problemWith("a_1234567890_abcdefgh"));
        assertEquals("Use only letters, numbers and underscores.", UsernameRules.problemWith("sean.noh"));
        assertNotNull(UsernameRules.problemWith("sean noh"));
        assertNotNull(UsernameRules.problemWith("séan"));
    }

    @Test
    void reservedNamesAndLookAlikesOfTheAppAreRefused() {
        assertEquals("That username isn't available.", UsernameRules.problemWith("admin"));
        assertNotNull(UsernameRules.problemWith("support"));
        assertNotNull(UsernameRules.problemWith("ledgerly_help"));
        assertNotNull(UsernameRules.problemWith("admin_sean"));
        assertNull(UsernameRules.problemWith("sean_admin"));
        ApiException e = assertThrows(ApiException.class, () -> UsernameRules.requireValid("@Moderator"));
        assertEquals("That username isn't available.", e.getMessage());
    }

    @Test
    void baseComesFromTheNameThenTheEmail() {
        assertEquals("sean_noh", UsernameRules.baseFrom("Sean Noh", "x@example.com"));
        assertEquals("jose_alvarez", UsernameRules.baseFrom("José Álvarez", "x@example.com"));
        assertEquals("mary_jane", UsernameRules.baseFrom("Mary-Jane", null));
        // A name that's really an email, or too short, falls back to the email's first part (without +tags).
        assertEquals("snoh", UsernameRules.baseFrom("snoh+deals@example.com", "snoh+deals@example.com"));
        assertEquals("kim_lee", UsernameRules.baseFrom("K", "Kim.Lee@example.com"));
        assertEquals("user", UsernameRules.baseFrom("李", "李@example.com"));
        assertEquals("user", UsernameRules.baseFrom("Admin", "admin@example.com"));
    }

    @Test
    void baseLeavesRoomForASuffix() {
        String base = UsernameRules.baseFrom("Bartholomew Montgomery Fitzgerald", null);
        assertEquals(15, base.length());
        assertNull(UsernameRules.problemWith(base + "12345"));
    }

    @Test
    void prefixPatternTakesUnderscoresLiterally() {
        assertEquals("sean!_n%", ProfileService.prefixPattern("sean_n"));
    }
}
