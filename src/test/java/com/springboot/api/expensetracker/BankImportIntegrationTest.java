package com.springboot.api.expensetracker;

import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.bank.BankConnection;
import com.springboot.api.expensetracker.bank.BankConnectionRepository;
import com.springboot.api.expensetracker.bank.BankService;
import com.springboot.api.expensetracker.bank.PlaidClient;
import com.springboot.api.expensetracker.bank.PlaidClient.Page;
import com.springboot.api.expensetracker.bank.PlaidClient.Transaction;
import com.springboot.api.expensetracker.bank.PlaidException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Bank import through the real security chain and H2. Only Plaid itself is scripted. */
@SpringBootTest(properties = "app.bank.token-key=test-only-bank-key-test-only-bank-key")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BankImportIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BankConnectionRepository connections;
    @Autowired BankService bankService;
    @MockitoBean PlaidClient plaid;
    private String bearer;
    private String access;
    private String prefix;

    @BeforeEach
    void setUp() throws Exception {
        prefix = UUID.randomUUID().toString().substring(0, 8);
        access = "access-" + prefix;
        bearer = signUp();
        when(plaid.isConfigured()).thenReturn(true);
        when(plaid.exchange(any())).thenReturn(new PlaidClient.Exchange(access, "item"));
    }

    private String signUp() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Tester", "email", "b" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        return "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
    }

    private ResultActions call(MockHttpServletRequestBuilder r) throws Exception {
        return mvc.perform(r.header("Authorization", bearer));
    }

    private ResultActions connect(String bank) throws Exception {
        return call(post("/api/bank/connect").contentType(MediaType.APPLICATION_JSON)
                .content("{\"publicToken\":\"p\",\"institutionId\":\"" + bank + "\",\"institutionName\":\"First Bank\"}"));
    }

    private ResultActions sync() throws Exception {
        return call(post("/api/bank/sync?force=true")).andExpect(status().isOk());
    }

    private Transaction t(String id, String date, String amount, String title, String primary, String detailed) {
        return new Transaction(prefix + id, false, LocalDate.parse(date), new BigDecimal(amount), title, primary, detailed);
    }

    private static Page page(List<Transaction> added, List<Transaction> modified, List<String> removed, String cursor, boolean more) {
        return new Page(added, modified, removed, cursor, more);
    }

    private ResultActions expenses() throws Exception {
        return call(get("/api/expenses/myexpense?sort=asc"));
    }

    @Test
    void onlySettledSpendingAndPayAreImported_acrossPages() throws Exception {
        connect("ins_1").andExpect(status().isOk());
        assertFalse(connections.findAll().stream().anyMatch(c -> c.getEncryptedAccessToken().contains(access)));
        when(plaid.sync(access, null)).thenReturn(page(List.of(
                t("1", "2026-12-01", "54.18", "Corner Market", "FOOD_AND_DRINK", "FOOD_AND_DRINK_GROCERIES"),
                t("2", "2026-12-02", "-2000", "Payroll", "INCOME", "INCOME_WAGES"),
                t("3", "2026-12-02", "300", "Card payment", "LOAN_PAYMENTS", "LOAN_PAYMENTS_CREDIT_CARD_PAYMENT"),
                new Transaction(prefix + "4", true, LocalDate.parse("2026-12-03"), new BigDecimal("9"), "Pending cafe", "FOOD_AND_DRINK", "")),
                List.of(), List.of(), "c1", true));
        when(plaid.sync(access, "c1")).thenReturn(page(List.of(
                t("5", "2026-12-04", "100", "To savings", "TRANSFER_OUT", ""),
                t("6", "2026-12-05", "12", "Mystery Shop", "", "")), List.of(), List.of(), "c2", false));

        sync().andExpect(jsonPath("$.added.length()").value(3))
                .andExpect(jsonPath("$.added[0].category").value("Groceries"))
                .andExpect(jsonPath("$.added[1].kind").value("INCOME"))
                .andExpect(jsonPath("$.added[1].category").value("Paycheck"))
                .andExpect(jsonPath("$.added[1].amount").value(2000.0))
                .andExpect(jsonPath("$.added[2].category").value("Other"));

        when(plaid.sync(access, "c2")).thenReturn(page(List.of(), List.of(), List.of(), "c2", false));
        sync().andExpect(jsonPath("$.added.length()").value(0));
        expenses().andExpect(jsonPath("$.length()").value(3));
        call(get("/api/expenses/dashboard?startDate=2026-12-01&endDate=2026-12-31"))
                .andExpect(jsonPath("$.totalSpent").value(66.18))
                .andExpect(jsonPath("$.totalIncome").value(2000.0));
    }

    @Test
    void storeRefundsArriveAsRefunds_payAsIncome_andTransfersStayOut() throws Exception {
        connect("ins_1");
        when(plaid.sync(access, null)).thenReturn(page(List.of(
                t("1", "2026-12-01", "80", "Target", "GENERAL_MERCHANDISE", ""),
                t("2", "2026-12-06", "-80", "Target", "GENERAL_MERCHANDISE", ""),
                t("3", "2026-12-06", "-1500", "Payroll", "INCOME", "INCOME_WAGES"),
                t("4", "2026-12-07", "-50", "From savings", "TRANSFER_IN", "")), List.of(), List.of(), "c1", false));

        sync().andExpect(jsonPath("$.added.length()").value(3))
                .andExpect(jsonPath("$.added[0].kind").value("EXPENSE"))
                .andExpect(jsonPath("$.added[1].kind").value("REFUND"))
                .andExpect(jsonPath("$.added[1].amount").value(80.0))
                .andExpect(jsonPath("$.added[2].kind").value("INCOME"));
        call(get("/api/expenses/dashboard?startDate=2026-12-01&endDate=2026-12-31"))
                .andExpect(jsonPath("$.totalSpent").value(0.0))
                .andExpect(jsonPath("$.totalIncome").value(1500.0));
    }

    @Test
    void aRefundTheUserTypedIsMatched_notAPurchaseOfTheSameAmount() throws Exception {
        call(post("/api/expenses/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Jacket back\",\"amount\":45,\"category\":\"Clothing\",\"date\":\"2026-12-10\",\"kind\":\"REFUND\"}"));
        connect("ins_1");
        when(plaid.sync(access, null)).thenReturn(page(List.of(
                t("1", "2026-12-11", "45", "ZARA", "GENERAL_MERCHANDISE", ""),
                t("2", "2026-12-11", "-45", "ZARA", "GENERAL_MERCHANDISE", "")), List.of(), List.of(), "c1", false));

        sync().andExpect(jsonPath("$.added.length()").value(1)).andExpect(jsonPath("$.added[0].kind").value("EXPENSE"));
        expenses().andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void aPurchaseTheUserAlreadyRecordedIsNotAddedAgain_andSurvivesABankRemoval() throws Exception {
        call(post("/api/expenses/create").contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Dinner with Sam\",\"amount\":27.35,\"category\":\"Gifts\",\"date\":\"2026-12-10\"}"));
        connect("ins_1");
        when(plaid.sync(access, null)).thenReturn(page(List.of(
                t("1", "2026-12-12", "27.35", "BISTRO", "FOOD_AND_DRINK", ""),
                t("2", "2026-12-12", "27.35", "BISTRO", "FOOD_AND_DRINK", "")), List.of(), List.of(), "c1", false));
        sync().andExpect(jsonPath("$.added.length()").value(1)); // one matched, the second is a real second purchase

        when(plaid.sync(access, "c1")).thenReturn(page(List.of(), List.of(), List.of(prefix + "1", prefix + "2"), "c2", false));
        sync().andExpect(jsonPath("$.removed").value(1));
        expenses().andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].title").value("Dinner with Sam"));
    }

    @Test
    void bankCorrectionsKeepTheUsersWording_andTheirCategoryIsReused() throws Exception {
        connect("ins_1");
        when(plaid.sync(access, null)).thenReturn(page(List.of(t("1", "2026-12-01", "40", "ACME", "", "")), List.of(), List.of(), "c1", false));
        long id = json.readTree(sync().andReturn().getResponse().getContentAsString()).at("/added/0/id").asLong();
        call(put("/api/expenses/" + id).contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"ACME\",\"amount\":40,\"category\":\"Pets\",\"date\":\"2026-12-01\"}")).andExpect(status().isOk());

        when(plaid.sync(access, "c1")).thenReturn(page(List.of(t("2", "2026-12-20", "15", "Acme", "", "")),
                List.of(t("1", "2026-12-01", "42.5", "ACME CORP", "", "")), List.of(), "c2", false));
        sync().andExpect(jsonPath("$.added[0].category").value("Pets"));
        expenses().andExpect(jsonPath("$[0].amount").value(42.5)).andExpect(jsonPath("$[0].title").value("ACME"))
                .andExpect(jsonPath("$[0].category").value("Pets"));
    }

    @Test
    void waitsForHistory_restartsWhenDataShifts_andAsksForLogin() throws Exception {
        connect("ins_1");
        when(plaid.sync(access, null)).thenReturn(page(List.of(), List.of(), List.of(), "", false));
        sync().andExpect(jsonPath("$.preparing").value(true));

        Transaction one = t("1", "2026-12-01", "5", "Cafe", "FOOD_AND_DRINK", "");
        doReturn(page(List.of(one), List.of(), List.of(), "c1", true)).when(plaid).sync(access, null);
        when(plaid.sync(access, "c1")).thenThrow(new PlaidException("TRANSACTIONS_SYNC_MUTATION_DURING_PAGINATION"))
                .thenReturn(page(List.of(), List.of(), List.of(), "c2", false));
        sync().andExpect(jsonPath("$.added.length()").value(1));

        when(plaid.sync(access, "c2")).thenThrow(new PlaidException("ITEM_LOGIN_REQUIRED"));
        sync().andExpect(jsonPath("$.connections[0].needsLogin").value(true));
    }

    @Test
    void balancesAreReadOnceInAFewMinutes_andRecoverAfterSigningInAgain() throws Exception {
        connect("ins_1");
        BankConnection c = connections.findAll().stream().max(Comparator.comparing(BankConnection::getId)).orElseThrow();
        when(plaid.accounts(access)).thenThrow(new PlaidException("ITEM_LOGIN_REQUIRED"));
        assertTrue(bankService.balances(c.getUserId(), false).isEmpty());
        call(get("/api/bank")).andExpect(jsonPath("$.connections[0].needsLogin").value(true))
                .andExpect(jsonPath("$.connections[0].balancesAt").isEmpty());

        doReturn(List.of(new PlaidClient.Account("a", "Brokerage", "1", "investment", "brokerage", new BigDecimal("10")))).when(plaid).accounts(access);
        assertEquals(1, bankService.balances(c.getUserId(), false).size(), "tried again without being asked");
        call(get("/api/bank")).andExpect(jsonPath("$.connections[0].needsLogin").value(false))
                .andExpect(jsonPath("$.connections[0].balancesAt").isNotEmpty());

        assertTrue(bankService.balances(c.getUserId(), false).isEmpty(), "read moments ago");
        assertEquals(1, bankService.balances(c.getUserId(), true).size(), "the Sync button always reads");
        verify(plaid, times(3)).accounts(access);
    }

    @Test
    void connectionsArePrivate_notDuplicated_andEndAtPlaid() throws Exception {
        connect("ins_1").andExpect(status().isOk());
        connect("ins_1").andExpect(status().isConflict());
        verify(plaid, times(1)).removeItem(access);

        long id = json.readTree(call(get("/api/bank")).andReturn().getResponse().getContentAsString()).at("/connections/0/id").asLong();
        String owner = bearer;
        bearer = signUp();
        call(delete("/api/bank/" + id)).andExpect(status().isNotFound());
        call(post("/api/bank/link-token?connectionId=" + id)).andExpect(status().isNotFound());
        call(get("/api/bank")).andExpect(jsonPath("$.connections.length()").value(0));
        bearer = owner;

        doThrow(new PlaidException("UNAVAILABLE")).when(plaid).removeItem(access);
        call(delete("/api/bank/" + id)).andExpect(status().isServiceUnavailable());
        call(delete("/api/auth/delete")).andExpect(status().is2xxSuccessful()); // never blocked by Plaid
        assertFalse(connections.existsById(id));
    }

    @Test
    void twoUsersCanHoldTheSameBankTransaction_forExampleAJointAccount() throws Exception {
        when(plaid.sync(access, null)).thenReturn(page(List.of(t("1", "2026-12-01", "5", "Cafe", "FOOD_AND_DRINK", "")),
                List.of(), List.of(), "c1", false));
        connect("ins_1");
        sync().andExpect(jsonPath("$.added.length()").value(1));
        bearer = signUp();
        connect("ins_1");
        sync().andExpect(jsonPath("$.added.length()").value(1));
    }

    @Test
    void staysOffWithoutKeys() throws Exception {
        when(plaid.isConfigured()).thenReturn(false);
        call(get("/api/bank")).andExpect(jsonPath("$.enabled").value(false));
        call(post("/api/bank/link-token")).andExpect(status().isServiceUnavailable());
        mvc.perform(get("/api/bank")).andExpect(status().isUnauthorized());
        verify(plaid, never()).createLinkToken(any(), eq(null));
    }
}
