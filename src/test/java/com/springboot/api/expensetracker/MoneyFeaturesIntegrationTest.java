package com.springboot.api.expensetracker;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.agent.llm.ChatCompletion;
import com.springboot.api.expensetracker.agent.llm.ChatCompletionClient;
import com.springboot.api.expensetracker.agent.llm.LlmException;
import com.springboot.api.expensetracker.agent.llm.ToolCall;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Receipts, statement import and budgets, through the real security chain and H2. Only the LLM is scripted. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MoneyFeaturesIntegrationTest {

    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0};

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired jakarta.persistence.EntityManagerFactory entityManagerFactory;
    @MockitoBean ChatCompletionClient llm;
    private String bearer;

    @BeforeEach
    void setUp() throws Exception {
        bearer = signUp();
        when(llm.isConfigured()).thenReturn(true);
    }

    private String signUp() throws Exception {
        String body = json.writeValueAsString(Map.of("name", "Tester", "email", "m" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        return "Bearer " + mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String body) throws Exception {
        return mvc.perform(request.header("Authorization", bearer).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions scan(byte[] image) throws Exception {
        return mvc.perform(multipart("/api/receipts/scan").file(new MockMultipartFile("image", "r.jpg", "image/jpeg", image))
                .header("Authorization", bearer));
    }

    private void modelReads(String args) {
        when(llm.complete(anyString(), anyList(), anyList())).thenReturn(
                new ChatCompletion(null, List.of(new ToolCall("1", "draft_expense", args)), Map.of()));
    }

    @Test
    void receiptBecomesAnUnsavedExpense() throws Exception {
        modelReads("{\"title\":\"Corner Market\",\"amount\":23.4,\"category\":\"groceries\",\"date\":\"2026-01-05\"}");
        scan(JPEG).andExpect(status().isOk())
                .andExpect(jsonPath("$.expense.category").value("Groceries"))
                .andExpect(jsonPath("$.expense.date").value("2026-01-05"))
                .andExpect(jsonPath("$.needsReview").value(false));
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer)).andExpect(jsonPath("$.length()").value(0));

        modelReads("{\"title\":\"Corner Market\",\"amount\":23.4,\"category\":\"groceries\"}");
        scan(JPEG).andExpect(jsonPath("$.needsReview").value(true));
    }

    @Test
    void whenTheDailyBudgetIsGoneOnlyTheAiStops() throws Exception {
        when(llm.complete(anyString(), anyList(), anyList())).thenThrow(new LlmException(LlmException.Reason.USER_DAILY_LIMIT, "used up", null));
        scan(JPEG).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.message").value("That's all the receipts the AI can read today. Add this one by hand, or scan it tomorrow."));
        send(post("/api/chat"), "{\"message\":\"How much did I spend?\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.response").value(org.hamcrest.Matchers.containsString("ask again tomorrow")));
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer)).andExpect(status().isOk());
    }

    @Test
    void unreadableOrWrongFilesGetAClearError() throws Exception {
        when(llm.complete(anyString(), anyList(), anyList())).thenReturn(new ChatCompletion("No total here.", List.of(), Map.of()));
        scan(JPEG).andExpect(status().isUnprocessableEntity());
        modelReads("{\"title\":\"x\",\"amount\":-5,\"category\":\"Food\"}");
        scan(JPEG).andExpect(status().isUnprocessableEntity());

        clearInvocations(llm);
        scan("<html>not an image</html>".getBytes()).andExpect(status().isUnsupportedMediaType());
        verify(llm, never()).complete(anyString(), anyList(), anyList());
        when(llm.isConfigured()).thenReturn(false);
        scan(JPEG).andExpect(status().isServiceUnavailable());
        mvc.perform(multipart("/api/receipts/scan").file(new MockMultipartFile("image", JPEG))).andExpect(status().isUnauthorized());
    }

    @Test
    void importingTheSameStatementTwiceAddsNothingNew() throws Exception {
        String coffee = "{\"title\":\"Coffee\",\"amount\":4.5,\"category\":\"Dining Out\",\"date\":\"2026-12-01\"}";
        String rent = "{\"title\":\"Rent\",\"amount\":900,\"category\":\"Rent\",\"date\":\"2026-12-02\"}";
        String file = "{\"expenses\":[" + coffee + "," + coffee + "," + rent + "]}";

        send(post("/api/expenses/import"), file).andExpect(status().isOk())
                .andExpect(jsonPath("$.added.length()").value(3)).andExpect(jsonPath("$.skipped").value(0));
        send(post("/api/expenses/import"), file)
                .andExpect(jsonPath("$.added.length()").value(0)).andExpect(jsonPath("$.skipped").value(3));
        send(post("/api/expenses/import"), "{\"expenses\":[]}").andExpect(status().isBadRequest());

        // One bad row rejects the file, leaving nothing half imported.
        send(post("/api/expenses/import"), "{\"expenses\":[" + rent.replace("900", "901") + "," + rent.replace("900", "902").replace("\"Rent\",\"date", "\"Lottery\",\"date") + "]}")
                .andExpect(status().isBadRequest());
        send(post("/api/expenses/import"), "{\"expenses\":[" + rent.replace("900", "0") + "]}").andExpect(status().isBadRequest());
        mvc.perform(get("/api/expenses/myexpense").header("Authorization", bearer)).andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void aLongStatementIsSavedInAFewStatements_notOnePerRow() throws Exception {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 300; i++) {
            rows.append(i == 0 ? "" : ",").append("{\"title\":\"Row ").append(i)
                    .append("\",\"amount\":1,\"category\":\"Other\",\"date\":\"2026-01-05\"}");
        }
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        send(post("/api/expenses/import"), "{\"expenses\":[" + rows + "]}").andExpect(jsonPath("$.added.length()").value(300));
        long statements = stats.getPrepareStatementCount();
        stats.setStatisticsEnabled(false);
        assertTrue(statements < 25, "used " + statements + " statements");
    }

    @Test
    void budgetsAreSetReplacedRemovedAndPrivate() throws Exception {
        send(put("/api/budgets"), "{\"category\":\"dining out\",\"amount\":200}").andExpect(status().isOk());
        send(put("/api/budgets"), "{\"category\":\"Dining Out\",\"amount\":150.5}")
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].amount").value(150.5));
        send(put("/api/budgets"), "{\"category\":\"Lottery\",\"amount\":1}").andExpect(status().isBadRequest());
        send(put("/api/budgets"), "{\"category\":\"Gas\",\"amount\":-1}").andExpect(status().isBadRequest());

        mvc.perform(get("/api/budgets").header("Authorization", signUp())).andExpect(jsonPath("$.length()").value(0));

        send(put("/api/budgets"), "{\"category\":\"Dining Out\",\"amount\":0}").andExpect(jsonPath("$.length()").value(0));
        send(put("/api/budgets"), "{\"category\":\"Gas\",\"amount\":60}").andExpect(status().isOk());
        mvc.perform(delete("/api/auth/delete").header("Authorization", bearer)).andExpect(status().is2xxSuccessful());
    }
}
