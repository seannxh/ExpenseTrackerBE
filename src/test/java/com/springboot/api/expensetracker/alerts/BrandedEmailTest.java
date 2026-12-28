package com.springboot.api.expensetracker.alerts;

import com.springboot.api.expensetracker.mail.BrandedEmail;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BrandedEmailTest {

    @Test
    void escapesUserTextAndKeepsAPlainTextCopy() {
        BrandedEmail.Rendered email = BrandedEmail.builder()
                .heading("A subscription renews soon")
                .row("<script>alert(1)</script> Plus", "about $9.99", "Expected Fri, Jan 2")
                .button("Review your spending", "https://app.example.com")
                .footer("Turn these off in Settings.")
                .build();
        assertFalse(email.html().contains("<script>"));
        assertTrue(email.html().contains("&lt;script&gt;"));
        assertTrue(email.html().contains("Ledgerly"));
        assertTrue(email.text().contains("- <script>alert(1)</script> Plus: about $9.99, Expected Fri, Jan 2"));
        assertTrue(email.text().contains("Review your spending: https://app.example.com"));
    }
}
