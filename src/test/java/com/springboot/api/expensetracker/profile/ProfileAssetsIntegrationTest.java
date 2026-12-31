package com.springboot.api.expensetracker.profile;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProfileAssetsIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean HomeValuationClient valuations;
    @MockitoBean CryptoPriceService prices;
    @MockitoBean WalletService wallets;
    @MockitoBean com.springboot.api.expensetracker.bank.BankService banks;

    private record Person(String bearer, String username) {
    }

    private Person signUp(String name) throws Exception {
        String body = json.writeValueAsString(Map.of("name", name, "email", "p" + UUID.randomUUID() + "@example.com", "password", "Password1"));
        String session = mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getCookie("session").getValue();
        String bearer = "Bearer " + session;
        return new Person(bearer, read(send(get("/api/profile"), bearer, null)).get("username").asString());
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String bearer, Object body) throws Exception {
        request.header("Authorization", bearer);
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode read(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private Map<String, Object> home() {
        Map<String, Object> h = new HashMap<>();
        h.put("type", "HOME");
        h.put("name", "Our house");
        h.put("value", "320000.00");
        h.put("address", "123 Main St, Houston, TX 77002");
        h.put("loanBalance", "250000.00");
        h.put("interestRate", "6.125");
        h.put("paymentsLeft", 312);
        h.put("monthlyPayment", "1850.00");
        h.put("purchaseYear", 2024);
        return h;
    }

    @Test
    void netWorthCountsLoansAndDebts() throws Exception {
        Person me = signUp("Net Worth");
        send(post("/api/assets"), me.bearer, home()).andExpect(status().isCreated());
        send(post("/api/assets"), me.bearer, Map.of("type", "RETIREMENT", "name", "Roth IRA", "value", "12000.50"))
                .andExpect(status().isCreated());
        send(post("/api/assets"), me.bearer, Map.of("type", "CREDIT_CARD", "name", "Visa", "value", "1500.25"))
                .andExpect(status().isCreated());

        JsonNode worth = read(send(get("/api/assets"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(0, new BigDecimal("332000.50").compareTo(worth.get("owned").decimalValue()));
        assertEquals(0, new BigDecimal("251500.25").compareTo(worth.get("owed").decimalValue()));
        assertEquals(0, new BigDecimal("80500.25").compareTo(worth.get("netWorth").decimalValue()));
        assertEquals("123 Main St, Houston, TX 77002", worth.get("assets").get(0).get("address").asString());

        send(post("/api/assets"), me.bearer, Map.of("type", "CASH", "name", "", "value", "-1"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void aHomePhotoIsSeenOnlyByWhoeverMaySeeTheHome() throws Exception {
        Person owner = signUp("Photo Owner");
        long id = read(send(post("/api/assets"), owner.bearer, home())).get("id").asLong();
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        JsonNode saved = read(mvc.perform(multipart("/api/assets/" + id + "/image")
                        .file(new org.springframework.mock.web.MockMultipartFile("image", "home.png", "image/png", png))
                        .header("Authorization", owner.bearer))
                .andExpect(status().isOk()));
        assertTrue(saved.hasNonNull("photoUpdatedAt"));
        String photo = "/api/people/" + owner.username + "/assets/" + id + "/image";
        send(get(photo), owner.bearer, null).andExpect(status().isOk());
        send(get("/api/assets/" + id + "/image"), owner.bearer, null).andExpect(status().isOk());

        // A friend who follows back still can't see it until the home is shown on the profile.
        Person friend = signUp("Photo Friend");
        send(post("/api/people/" + owner.username + "/follow"), friend.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + friend.username + "/follow"), owner.bearer, null).andExpect(status().isOk());
        send(get(photo), friend.bearer, null).andExpect(status().isNotFound());
        Map<String, Object> shown = home();
        shown.put("showOnProfile", true);
        send(put("/api/assets/" + id), owner.bearer, shown).andExpect(status().isOk());
        send(get(photo), friend.bearer, null).andExpect(status().isOk());

        Person stranger = signUp("Photo Stranger");
        send(get(photo), stranger.bearer, null).andExpect(status().isNotFound());

        // Not a picture: refused. Then removing the photo hides it from everyone.
        mvc.perform(multipart("/api/assets/" + id + "/image")
                        .file(new org.springframework.mock.web.MockMultipartFile("image", "x.png", "image/png", "not a picture".getBytes()))
                        .header("Authorization", owner.bearer))
                .andExpect(status().isBadRequest());
        send(delete("/api/assets/" + id + "/image"), owner.bearer, null).andExpect(status().isOk());
        send(get(photo), owner.bearer, null).andExpect(status().isNotFound());
    }

    @Test
    void theHomeTypeIsSavedAndSentWithTheEstimate() throws Exception {
        Person me = signUp("Condo Owner");
        Map<String, Object> condo = home();
        condo.put("homeType", "CONDO");
        JsonNode saved = read(send(post("/api/assets"), me.bearer, condo));
        assertEquals("CONDO", saved.get("homeType").asString());

        when(valuations.isConfigured()).thenReturn(true);
        org.mockito.ArgumentCaptor<HomeValuationClient.Property> asked =
                org.mockito.ArgumentCaptor.forClass(HomeValuationClient.Property.class);
        when(valuations.estimate(asked.capture())).thenReturn(Optional.of(new HomeValuationClient.Estimate(
                new BigDecimal("300000.00"), null, null, null)));
        send(post("/api/assets/" + saved.get("id").asLong() + "/revalue"), me.bearer, null).andExpect(status().isOk());
        assertEquals(HomeType.CONDO, asked.getValue().homeType());
    }

    @Test
    void netWorthKeepsOnePointADayOnlyForTheOwner() throws Exception {
        Person me = signUp("History Owner");
        assertEquals(0, read(send(get("/api/assets/history"), me.bearer, null)).size(), "history starts empty");

        send(post("/api/assets"), me.bearer, home()).andExpect(status().isCreated());
        send(get("/api/assets"), me.bearer, null).andExpect(status().isOk());
        send(get("/api/assets"), me.bearer, null).andExpect(status().isOk());
        JsonNode points = read(send(get("/api/assets/history?range=all"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(1, points.size(), "loading twice in a day updates the same point");
        assertEquals(0, new BigDecimal("70000.00").compareTo(points.get(0).get("net").decimalValue()));

        Person other = signUp("Not The Owner");
        assertEquals(0, read(send(get("/api/assets/history?range=all"), other.bearer, null)).size(), "nobody else's points show");
        send(get("/api/assets/history?range=week"), me.bearer, null).andExpect(status().isBadRequest());
    }

    @Test
    void reValuingAHomeSavesTheEstimateOncePerDay() throws Exception {
        Person me = signUp("Home Owner");
        long id = read(send(post("/api/assets"), me.bearer, home())).get("id").asLong();

        when(valuations.isConfigured()).thenReturn(false);
        send(post("/api/assets/" + id + "/revalue"), me.bearer, null).andExpect(status().isServiceUnavailable());

        when(valuations.isConfigured()).thenReturn(true);
        when(valuations.estimate(org.mockito.ArgumentMatchers.any())).thenReturn(Optional.of(new HomeValuationClient.Estimate(
                new BigDecimal("345000.00"), new BigDecimal("330000.00"), new BigDecimal("360000.00"), "123 Main St, Houston, TX 77002")));
        JsonNode result = read(send(post("/api/assets/" + id + "/revalue"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(0, new BigDecimal("345000.00").compareTo(result.get("estimate").decimalValue()));
        assertEquals(0, new BigDecimal("320000.00").compareTo(result.get("asset").get("value").decimalValue()),
                "your own value stays until you choose the estimate");
        assertEquals("123 Main St, Houston, TX 77002", result.get("matchedAddress").asString());

        send(post("/api/assets/" + id + "/revalue"), me.bearer, null).andExpect(status().isTooManyRequests());

        long second = read(send(post("/api/assets"), me.bearer, home())).get("id").asLong();
        when(valuations.estimate(org.mockito.ArgumentMatchers.any())).thenThrow(new HomeValuationClient.LookupFailed(
                HomeValuationClient.LookupFailed.Reason.KEY_REJECTED, "RentCast returned 401"));
        JsonNode rejected = read(send(post("/api/assets/" + second + "/revalue"), me.bearer, null)
                .andExpect(status().isServiceUnavailable()));
        assertTrue(rejected.toString().contains("RENTCAST_API_KEY"));

        Person other = signUp("Not Mine");
        send(post("/api/assets/" + id + "/revalue"), other.bearer, null).andExpect(status().isNotFound());
    }

    @Test
    void profilesArePrivateUnlessYouFollowEachOther() throws Exception {
        Person owner = signUp("Private Owner");
        Person fan = signUp("Fan Person");
        Map<String, Object> shared = home();
        shared.put("showOnProfile", true);
        send(post("/api/assets"), owner.bearer, shared).andExpect(status().isCreated());
        send(post("/api/assets"), owner.bearer, Map.of("type", "CASH", "name", "Savings", "value", "5000"))
                .andExpect(status().isCreated());

        send(post("/api/people/" + owner.username + "/follow"), fan.bearer, null).andExpect(status().isOk());
        JsonNode oneWay = read(send(get("/api/people/" + owner.username + "/showcase"), fan.bearer, null));
        assertFalse(oneWay.get("visible").asBoolean());
        assertEquals("YOU_FOLLOW", oneWay.get("followStatus").asString());
        assertNull(oneWay.get("assets"));

        send(post("/api/people/" + fan.username + "/follow"), owner.bearer, null).andExpect(status().isOk());
        JsonNode mutual = read(send(get("/api/people/" + owner.username + "/showcase"), fan.bearer, null));
        assertTrue(mutual.get("visible").asBoolean());
        assertEquals("MUTUAL", mutual.get("followStatus").asString());
        assertEquals(1, mutual.get("assets").size(), "only the asset the owner shared");
        assertNull(mutual.get("assets").get(0).get("address"), "a shared home never shows where it is");
        assertNull(mutual.get("assets").get(0).get("loanBalance"));
        assertNull(mutual.get("netWorth"), "net worth is hidden until the owner shares it");
        assertNull(mutual.get("monthSpending"));
        assertNotNull(mutual.get("posts"));
        assertNull(mutual.get("privacy"), "only the owner sees their settings");

        send(put("/api/profile/privacy"), owner.bearer, Map.of("netWorth", true, "posts", false)).andExpect(status().isOk());
        JsonNode after = read(send(get("/api/people/" + owner.username + "/showcase"), fan.bearer, null));
        assertEquals(0, new BigDecimal("75000.00").compareTo(after.get("netWorth").decimalValue()));
        assertNull(after.get("posts"));

        JsonNode own = read(send(get("/api/people/" + owner.username + "/showcase"), owner.bearer, null));
        assertEquals("SELF", own.get("followStatus").asString());
        assertEquals(2, own.get("assets").size());
        assertTrue(own.get("privacy").get("netWorth").asBoolean());
    }

    @Test
    void linkedAccountsComeInAsAssetsAndUpdateInPlace() throws Exception {
        Person me = signUp("Linked Saver");
        when(banks.balances(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(java.util.List.of(
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Fidelity",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-roth", "Roth IRA", "1234", "investment", "roth", new BigDecimal("15250.10"))),
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Chase",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-card", "Sapphire", "9876", "credit", "credit card", new BigDecimal("420.00"))),
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Chase",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-home", "Mortgage", "5555", "loan", "mortgage", new BigDecimal("250000")))));

        JsonNode first = read(send(post("/api/assets/sync"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(2, first.get("assets").size(), "the mortgage stays on the home's own page");
        assertEquals("RETIREMENT", first.get("assets").get(0).get("type").asString());
        assertEquals("PLAID", first.get("assets").get(0).get("source").asString());
        assertEquals(0, new BigDecimal("14830.10").compareTo(first.get("netWorth").decimalValue()));

        when(banks.balances(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(java.util.List.of(
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Fidelity",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-roth", "Roth IRA", "1234", "investment", "roth", new BigDecimal("16000.00")))));
        JsonNode second = read(send(post("/api/assets/sync"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(2, second.get("assets").size(), "an account already brought in is updated, not added again");
        assertEquals(0, new BigDecimal("16000.00").compareTo(second.get("assets").get(0).get("value").decimalValue()));

        // Opening the app updates what's here, but doesn't bring back an account the user deleted.
        send(delete("/api/assets/" + second.get("assets").get(1).get("id").asLong()), me.bearer, null).andExpect(status().isNoContent());
        when(banks.balances(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.eq(false))).thenReturn(java.util.List.of(
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Fidelity",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-roth", "Roth IRA", "1234", "investment", "roth", new BigDecimal("16500.00"))),
                new com.springboot.api.expensetracker.bank.BankService.AccountBalance("Chase",
                        new com.springboot.api.expensetracker.bank.PlaidClient.Account("acc-card", "Sapphire", "9876", "credit", "credit card", new BigDecimal("420.00")))));
        JsonNode opened = read(send(post("/api/assets/sync?force=false"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(1, opened.get("assets").size());
        assertEquals(0, new BigDecimal("16500.00").compareTo(opened.get("netWorth").decimalValue()));

        // Someone else's sync and net worth never hold it.
        Person other = signUp("Curious Friend");
        assertEquals(0, read(send(get("/api/assets"), other.bearer, null)).get("assets").size());
        JsonNode seen = read(send(get("/api/people/" + me.username + "/showcase"), other.bearer, null));
        assertFalse(seen.get("visible").asBoolean());
        assertNull(seen.get("assets"));
        assertNull(seen.get("netWorth"));
    }

    @Test
    void goalsShowProgressAndOnlyTheOwnerSeesThem() throws Exception {
        Person me = signUp("Goal Setter");
        Map<String, Object> goal = new HashMap<>();
        goal.put("title", "New laptop");
        goal.put("targetAmount", "1500");
        goal.put("savedAmount", "300");
        goal.put("imageUrl", "preset:laptop");
        JsonNode made = read(send(post("/api/goals"), me.bearer, goal).andExpect(status().isCreated()));
        assertEquals(20, made.get("percent").asInt());
        goal.put("imageUrl", "javascript:alert(1)");
        send(post("/api/goals"), me.bearer, goal).andExpect(status().isBadRequest());

        JsonNode progress = read(send(get("/api/progress"), me.bearer, null).andExpect(status().isOk()));
        assertEquals("Seedling", progress.get("level").get("name").asString());
        assertEquals("dreamer", progress.get("badges").get(0).get("id").asString());

        JsonNode own = read(send(get("/api/people/" + me.username + "/showcase"), me.bearer, null));
        assertEquals(1, own.get("goals").size());
        assertEquals("Seedling", own.get("level").get("name").asString());

        Person friend = signUp("Goal Friend");
        send(post("/api/people/" + me.username + "/follow"), friend.bearer, null).andExpect(status().isOk());
        send(post("/api/people/" + friend.username + "/follow"), me.bearer, null).andExpect(status().isOk());
        JsonNode seen = read(send(get("/api/people/" + me.username + "/showcase"), friend.bearer, null));
        assertNull(seen.get("goals"), "goals stay private");
        assertNotNull(seen.get("level"), "levels show to mutual followers by default");
        assertNull(seen.get("percentSaved"), "spending stays hidden by default");
    }

    @Test
    void uploadedPhotosShowOnlyToMutualFollowers() throws Exception {
        Person me = signUp("Photo Owner");
        Person stranger = signUp("Photo Stranger");
        byte[] png = new byte[]{(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0, 0, 0, 13, 1, 2, 3};
        var file = new org.springframework.mock.web.MockMultipartFile("image", "me.png", "image/png", png);
        JsonNode after = read(mvc.perform(multipart("/api/profile/photo/avatar").file(file).header("Authorization", me.bearer))
                .andExpect(status().isOk()));
        assertTrue(after.get("avatarPhoto").asBoolean());
        send(get("/api/people/" + me.username + "/photo/avatar"), me.bearer, null).andExpect(status().isOk());
        send(get("/api/people/" + me.username + "/photo/avatar"), stranger.bearer, null).andExpect(status().isNotFound());

        var text = new org.springframework.mock.web.MockMultipartFile("image", "x.png", "image/png", "not a picture at all".getBytes());
        mvc.perform(multipart("/api/profile/photo/cover").file(text).header("Authorization", me.bearer)).andExpect(status().isBadRequest());
    }

    @Test
    void cryptoIsWorthTheAmountTimesTheLivePrice() throws Exception {
        Person me = signUp("Coin Holder");
        when(prices.usd(org.mockito.ArgumentMatchers.anyCollection())).thenReturn(Map.of("ethereum", new BigDecimal("3000")));
        Map<String, Object> eth = new HashMap<>();
        eth.put("type", "CRYPTO");
        eth.put("name", "Ethereum");
        eth.put("value", "0");
        eth.put("coinId", "ethereum");
        eth.put("coinSymbol", "eth");
        eth.put("quantity", "0.5");
        eth.put("costBasis", "1200");
        JsonNode made = read(send(post("/api/assets"), me.bearer, eth).andExpect(status().isCreated()));
        assertEquals(0, new BigDecimal("1500.00").compareTo(made.get("value").decimalValue()));
        assertEquals("ETH", made.get("coinSymbol").asString());

        when(prices.usd(org.mockito.ArgumentMatchers.anyCollection())).thenReturn(Map.of("ethereum", new BigDecimal("4000")));
        JsonNode saved = read(send(get("/api/assets"), me.bearer, null));
        assertNotEquals(0, new BigDecimal("2000.00").compareTo(saved.get("netWorth").decimalValue()), "the plain list shows saved values right away");
        JsonNode worth = read(send(post("/api/assets/crypto/refresh"), me.bearer, null).andExpect(status().isOk()));
        assertEquals(0, new BigDecimal("2000.00").compareTo(worth.get("netWorth").decimalValue()), "net worth follows the price");
        assertEquals(0, new BigDecimal("2000.00").compareTo(read(send(get("/api/assets"), me.bearer, null)).get("netWorth").decimalValue()),
                "and the new value is saved");

        eth.remove("quantity");
        send(post("/api/assets"), me.bearer, eth).andExpect(status().isBadRequest());
    }

    @Test
    void aWalletShowsEveryPricedCoinAndSkipsTheRest() throws Exception {
        Person me = signUp("Wallet Holder");
        String addr = "0x52908400098527886E0F7030069857D2E4169EE7";
        when(prices.usd(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(Map.of("ethereum", new BigDecimal("3000"), "tether", new BigDecimal("1")));
        when(wallets.read(WalletService.Chain.EVM, addr)).thenReturn(java.util.Optional.of(List.of(
                new WalletService.Holding("ethereum", "ETH", "Ethereum", new BigDecimal("1")),
                new WalletService.Holding("ethereum", "ETH", "Base", new BigDecimal("0.5")),
                new WalletService.Holding("tether", "USDT", "Ethereum", new BigDecimal("250")),
                new WalletService.Holding("scam-airdrop", "FREE", "Ethereum", new BigDecimal("1000000")))));
        Map<String, Object> w = new HashMap<>();
        w.put("type", "CRYPTO");
        w.put("name", "My wallet");
        w.put("value", "0");
        w.put("walletChain", "EVM");
        w.put("walletAddress", addr);
        JsonNode made = read(send(post("/api/assets"), me.bearer, w).andExpect(status().isCreated()));
        assertEquals(0, new BigDecimal("4750.00").compareTo(made.get("value").decimalValue()), "unpriced coins don't count");
        assertEquals(3, made.get("holdings").size());
        assertEquals("Ethereum", made.get("holdings").get(0).get("network").asString(), "biggest first");

        when(wallets.read(WalletService.Chain.EVM, addr)).thenReturn(java.util.Optional.of(List.of(
                new WalletService.Holding("ethereum", "ETH", "Ethereum", new BigDecimal("2")))));
        JsonNode worth = read(send(post("/api/assets/crypto/refresh"), me.bearer, null));
        assertEquals(0, new BigDecimal("6000.00").compareTo(worth.get("netWorth").decimalValue()), "it follows the wallet");

        w.put("walletAddress", "not-an-address");
        send(post("/api/assets"), me.bearer, w).andExpect(status().isBadRequest());
        w.put("walletChain", "MOON");
        w.put("walletAddress", addr);
        send(post("/api/assets"), me.bearer, w).andExpect(status().isBadRequest());
    }

    @Test
    void aHomeAddressInPartsBuildsTheFullAddress() throws Exception {
        Person me = signUp("Home Owner");
        Map<String, Object> home = new HashMap<>();
        home.put("type", "HOME");
        home.put("name", "Our place");
        home.put("value", "300000");
        home.put("street", "123 Main St");
        home.put("unit", "Apt 4");
        home.put("city", "Houston");
        home.put("state", "tx");
        home.put("zip", "77002");
        JsonNode made = read(send(post("/api/assets"), me.bearer, home).andExpect(status().isCreated()));
        assertEquals("123 Main St Apt 4, Houston, TX 77002", made.get("address").asString());
        assertEquals("TX", made.get("state").asString());
        home.put("zip", "7700");
        send(post("/api/assets"), me.bearer, home).andExpect(status().isBadRequest());
        home.put("zip", "77002");
        home.remove("city");
        send(post("/api/assets"), me.bearer, home).andExpect(status().isBadRequest());
    }

    @Test
    void photoLinksMustBeHttps() throws Exception {
        Person me = signUp("Photo Person");
        send(put("/api/profile/photos"), me.bearer, Map.of("avatarUrl", "http://example.com/a.png"))
                .andExpect(status().isBadRequest());
        JsonNode saved = read(send(put("/api/profile/photos"), me.bearer,
                Map.of("backgroundUrl", "https://example.com/bg.jpg")).andExpect(status().isOk()));
        assertEquals("https://example.com/bg.jpg", saved.get("backgroundUrl").asString());
    }
}
