package com.springboot.api.expensetracker.profile;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Reads what a public wallet address holds, read-only, from free public endpoints that need no key or sign-up.
 * Each chain's own coin is read, plus the best-known tokens on Ethereum, Solana and Tron. Tokens come only from the
 * lists below, so airdropped spam never counts. Results are cached for five minutes, and most chains have a second
 * endpoint in case the first is down.
 */
@Service
public class WalletService {

    /** One coin found in a wallet. {@code network} says where, such as "Base" for ETH held on Base. */
    public record Holding(String coinId, String symbol, String network, BigDecimal amount) {
    }

    public enum Chain {
        BITCOIN("Bitcoin", "bitcoin", "BTC", "^(bc1[02-9ac-hj-np-z]{11,87}|[13][a-km-zA-HJ-NP-Z1-9]{25,34})$"),
        EVM("Ethereum", "ethereum", "ETH", "^0x[0-9a-fA-F]{40}$"),
        SOLANA("Solana", "solana", "SOL", "^[1-9A-HJ-NP-Za-km-z]{32,44}$"),
        LITECOIN("Litecoin", "litecoin", "LTC", "^(ltc1[02-9ac-hj-np-z]{11,87}|[LM3][a-km-zA-HJ-NP-Z1-9]{26,33})$"),
        DOGECOIN("Dogecoin", "dogecoin", "DOGE", "^[DA9][1-9A-HJ-NP-Za-km-z]{25,34}$"),
        XRP("XRP", "ripple", "XRP", "^r[1-9A-HJ-NP-Za-km-z]{24,34}$"),
        TRON("Tron", "tron", "TRX", "^T[1-9A-HJ-NP-Za-km-z]{33}$"),
        CARDANO("Cardano", "cardano", "ADA", "^addr1[02-9ac-hj-np-z]{50,120}$");

        public final String label;
        public final String coinId;
        public final String symbol;
        private final Pattern address;

        Chain(String label, String coinId, String symbol, String address) {
            this.label = label;
            this.coinId = coinId;
            this.symbol = symbol;
            this.address = Pattern.compile(address);
        }

        public boolean validAddress(String a) {
            return a != null && address.matcher(a).matches();
        }

        public static Optional<Chain> parse(String s) {
            return Arrays.stream(values()).filter(c -> c.name().equalsIgnoreCase(s == null ? "" : s.trim())).findFirst();
        }
    }

    private record Token(String address, String coinId, String symbol, int decimals) {
    }

    private record Evm(String network, String coinId, String symbol, List<String> rpc) {
    }

    private static final List<Evm> EVM_NETWORKS = List.of(
            new Evm("Ethereum", "ethereum", "ETH", List.of("https://ethereum-rpc.publicnode.com", "https://eth.llamarpc.com")),
            new Evm("BNB Chain", "binancecoin", "BNB", List.of("https://bsc-rpc.publicnode.com", "https://bsc-dataseed.binance.org")),
            new Evm("Polygon", "polygon-ecosystem-token", "POL", List.of("https://polygon-bor-rpc.publicnode.com", "https://polygon-rpc.com")),
            new Evm("Base", "ethereum", "ETH", List.of("https://base-rpc.publicnode.com", "https://mainnet.base.org")),
            new Evm("Arbitrum", "ethereum", "ETH", List.of("https://arbitrum-one-rpc.publicnode.com", "https://arb1.arbitrum.io/rpc")),
            new Evm("Optimism", "ethereum", "ETH", List.of("https://optimism-rpc.publicnode.com", "https://mainnet.optimism.io")),
            new Evm("Avalanche", "avalanche-2", "AVAX", List.of("https://avalanche-c-chain-rpc.publicnode.com", "https://api.avax.network/ext/bc/C/rpc")));

    /** Top ERC-20 tokens by market value on Ethereum. A wrong or retired address just reads as zero. */
    static final List<Token> ERC20 = List.of(
            new Token("0xdAC17F958D2ee523a2206206994597C13D831ec7", "tether", "USDT", 6),
            new Token("0xA0b86991c6218b36c1d19D4a2e9Eb0cE3606eB48", "usd-coin", "USDC", 6),
            new Token("0x2260FAC5E5542a773Aa44fBCfeDf7C193bc2C599", "wrapped-bitcoin", "WBTC", 8),
            new Token("0xC02aaA39b223FE8D0A0e5C4F27eAD9083C756Cc2", "weth", "WETH", 18),
            new Token("0xae7ab96520DE3A18E5e111B5EaAb095312D7fE84", "staked-ether", "STETH", 18),
            new Token("0x514910771AF9Ca656af840dff83E8264EcF986CA", "chainlink", "LINK", 18),
            new Token("0x95aD61b0a150d79219dCF64E1E6Cc01f0B64C4cE", "shiba-inu", "SHIB", 18),
            new Token("0x6982508145454Ce325dDbE47a25d4ec3d2311933", "pepe", "PEPE", 18),
            new Token("0x1f9840a85d5aF5bf1D1762F925BDADdC4201F984", "uniswap", "UNI", 18),
            new Token("0x6B175474E89094C44Da98b954EedeAC495271d0F", "dai", "DAI", 18),
            new Token("0x4c9EDD5852cd905f086C759E8383e09bff1E68B3", "ethena-usde", "USDE", 18),
            new Token("0x57e114B691Db790C35207b2e685D4A43181e6061", "ethena", "ENA", 18),
            new Token("0x7Fc66500c84A76Ad7e9c93437bFc5Ac33E2DDaE9", "aave", "AAVE", 18),
            new Token("0x9f8F72aA9304c8B593d555F12eF6589cC3A579A2", "maker", "MKR", 18),
            new Token("0x5A98FcBEA516Cf06857215779Fd812CA3beF1B32", "lido-dao", "LDO", 18),
            new Token("0xfAbA6f8e4a5E8Ab82F62fe7C39859FA577269BE3", "ondo-finance", "ONDO", 18),
            new Token("0x455e53CBB86018Ac2B8092FdCd39d8444aFFC3F6", "polygon-ecosystem-token", "POL", 18),
            new Token("0xaea46A60368A7bD060eec7DF8CBa43b7EF41Ad85", "fetch-ai", "FET", 18),
            new Token("0x6De037ef9aD2725EB40118Bb1702EBb27e4Aeb24", "render-token", "RNDR", 18),
            new Token("0xc944E90C64B2c07662A292be6244BDf05Cda44a7", "the-graph", "GRT", 18),
            new Token("0x4d224452801ACEd8B2F0aebE155379bb5D594381", "apecoin", "APE", 18));

    /** Top SPL tokens by market value on Solana, keyed by mint. */
    static final Map<String, Token> SPL = map(
            new Token("EPjFWdd5AufqSSqeM2qN1xzybapC8G4wEGGkZwyTDt1v", "usd-coin", "USDC", 6),
            new Token("Es9vMFrzaCERmJfrF4H2FYD4KCoNkY11McCe8BenwNYB", "tether", "USDT", 6),
            new Token("JUPyiwrYJFskUPiHa7hkeR8VUtAeFoSYbKedZNsDvCN", "jupiter-exchange-solana", "JUP", 6),
            new Token("DezXAZ8z7PnrnRJjz3wXBoRgixCa6xjnB7YaB1pPB263", "bonk", "BONK", 5),
            new Token("EKpQGSJtjMFqKZ9KQanSqYXRcF8fBopzLHYxdM65zcjm", "dogwifcoin", "WIF", 6),
            new Token("HZ1JovNiVvGrGNiiYvEozEVgZ58xaU3RKwX8eACQBCt3", "pyth-network", "PYTH", 6),
            new Token("4k3Dyjzvzp8eMZWUXbBCjEvwSkkk59S5iCNLY3QrkX6R", "raydium", "RAY", 6),
            new Token("jtojtomepa8beP8AuQc6eXt5FriJwfFMwQx2v2f9mCL", "jito-governance-token", "JTO", 9),
            new Token("6p6xgHyF7AeE6TZkSmFsko444wqoP15icUSqi2jfGiPN", "official-trump", "TRUMP", 6),
            new Token("mSoLzYCxHdYgdzU16g5QSh3i5K3z3KZK7ytfqcJm7So", "msol", "MSOL", 9),
            new Token("rndrizKT3MK1iimdxRdWabcF7Zg7AR5T4nud4EkHBof", "render-token", "RENDER", 8),
            new Token("7GCihgDB8fe6KNjn2MYtkzZcRjQy3t9GHdC8uHYmW2hr", "popcat", "POPCAT", 9));

    /** Top TRC-20 tokens on Tron, keyed by contract. */
    static final Map<String, Token> TRC20 = map(
            new Token("TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t", "tether", "USDT", 6),
            new Token("TEkxiTehnzSmSe2XqrBj4w32RUN966rdz8", "usd-coin", "USDC", 6));

    static final Duration TTL = Duration.ofMinutes(5);
    static final int MAX_HOLDINGS = 30;

    private record Cached(List<Holding> holdings, Instant at) {
    }

    private final RestTemplate http;
    private final Clock clock = Clock.systemUTC();
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();
    private final Map<String, Instant> failed = new ConcurrentHashMap<>();

    public WalletService(RestTemplateBuilder builder) {
        this.http = builder.setConnectTimeout(Duration.ofSeconds(3)).setReadTimeout(Duration.ofSeconds(6)).build();
    }

    /** What the address holds (coins with a zero amount left out), or empty when the chain couldn't be read. */
    public Optional<List<Holding>> read(Chain chain, String address) {
        String key = chain + ":" + address;
        Instant now = Instant.now(clock);
        Cached c = cache.get(key);
        if (c != null && c.at().plus(TTL).isAfter(now)) return Optional.of(c.holdings());
        Instant down = failed.get(key);
        if (down != null && down.plus(Duration.ofMinutes(1)).isAfter(now)) return Optional.empty(); // don't hammer a chain that just failed
        List<Holding> found = switch (chain) {
            case BITCOIN -> utxo(chain, address, List.of("https://mempool.space/api/address/", "https://blockstream.info/api/address/"));
            case LITECOIN -> utxo(chain, address, List.of("https://litecoinspace.org/api/address/"));
            case DOGECOIN -> one(chain, units(get("https://api.blockcypher.com/v1/doge/main/addrs/" + address + "/balance"), "final_balance"), 8);
            case XRP -> xrp(address);
            case TRON -> tron(address);
            case CARDANO -> cardano(address);
            case SOLANA -> solana(address);
            case EVM -> evm(address);
        };
        if (found == null) {
            failed.put(key, now);
            return Optional.empty();
        }
        List<Holding> held = found.stream().filter(h -> h.amount().signum() > 0).limit(MAX_HOLDINGS).toList();
        cache.put(key, new Cached(held, now));
        return Optional.of(held);
    }

    private List<Holding> utxo(Chain chain, String address, List<String> bases) {
        for (String base : bases) {
            JsonNode r = get(base + address);
            if (r == null) continue;
            BigInteger sats = BigInteger.ZERO;
            boolean ok = true;
            for (String part : List.of("chain_stats", "mempool_stats")) {
                BigInteger in = units(r.path(part), "funded_txo_sum"), out = units(r.path(part), "spent_txo_sum");
                if (in == null || out == null) ok = false;
                else sats = sats.add(in).subtract(out);
            }
            if (ok) return one(chain, sats.max(BigInteger.ZERO), 8);
        }
        return null;
    }

    private List<Holding> xrp(String address) {
        Map<String, Object> body = Map.of("method", "account_info",
                "params", List.of(Map.of("account", address, "ledger_index", "validated")));
        for (String url : List.of("https://s1.ripple.com:51234/", "https://xrplcluster.com/")) {
            JsonNode r = post(url, body);
            if (r == null) continue;
            if ("actNotFound".equals(r.path("result").path("error").asText())) return List.of();
            BigInteger drops = integer(r.path("result").path("account_data").path("Balance"));
            if (drops != null) return one(Chain.XRP, drops, 6);
        }
        return null;
    }

    private List<Holding> tron(String address) {
        JsonNode r = get("https://api.trongrid.io/v1/accounts/" + address);
        if (r == null || !r.path("data").isArray()) return null;
        if (r.path("data").isEmpty()) return List.of();
        JsonNode acct = r.path("data").get(0);
        List<Holding> out = new ArrayList<>(one(Chain.TRON, Optional.ofNullable(integer(acct.path("balance"))).orElse(BigInteger.ZERO), 6));
        for (JsonNode entry : acct.path("trc20")) {
            entry.fields().forEachRemaining(f -> {
                Token t = TRC20.get(f.getKey());
                BigInteger v = integer(f.getValue());
                if (t != null && v != null) out.add(token(t, v, "Tron"));
            });
        }
        return out;
    }

    private List<Holding> cardano(String address) {
        JsonNode r = post("https://api.koios.rest/api/v1/address_info", Map.of("_addresses", List.of(address)));
        if (r == null || !r.isArray()) return null;
        if (r.isEmpty()) return List.of();
        BigInteger lovelace = integer(r.get(0).path("balance"));
        return lovelace == null ? null : one(Chain.CARDANO, lovelace, 6);
    }

    private List<Holding> solana(String address) {
        Map<String, Object> balance = rpcBody("getBalance", List.of(address));
        Map<String, Object> tokens = rpcBody("getTokenAccountsByOwner", List.of(address,
                Map.of("programId", "TokenkegQfeZyiNwAJbNbGKPFXCWuBvf9Ss623VQ5DA"), Map.of("encoding", "jsonParsed")));
        for (String url : List.of("https://api.mainnet-beta.solana.com", "https://solana-rpc.publicnode.com")) {
            BigInteger lamports = rpc(url, balance, r -> integer(r.path("result").path("value")));
            if (lamports == null) continue;
            List<Holding> out = new ArrayList<>(one(Chain.SOLANA, lamports, 9));
            JsonNode t = post(url, tokens);
            if (t != null) {
                for (JsonNode acct : t.path("result").path("value")) {
                    JsonNode info = acct.path("account").path("data").path("parsed").path("info");
                    Token tok = SPL.get(info.path("mint").asText());
                    BigInteger raw = integer(info.path("tokenAmount").path("amount"));
                    if (tok != null && raw != null) out.add(token(tok, raw, "Solana"));
                }
            }
            return merge(out);
        }
        return null;
    }

    /** The native coin on every EVM network at once, plus the listed ERC-20 tokens on Ethereum. */
    private List<Holding> evm(String address) {
        List<CompletableFuture<List<Holding>>> parts = new ArrayList<>();
        for (Evm n : EVM_NETWORKS) {
            parts.add(CompletableFuture.supplyAsync(() -> {
                for (String url : n.rpc()) {
                    BigInteger wei = rpc(url, rpcBody("eth_getBalance", List.of(address, "latest")), r -> hex(r.path("result").asText(null)));
                    if (wei != null) return List.of(new Holding(n.coinId(), n.symbol(), n.network(), scale(wei, 18)));
                }
                return null;
            }).completeOnTimeout(null, 10, java.util.concurrent.TimeUnit.SECONDS));
        }
        parts.add(CompletableFuture.supplyAsync(() -> erc20(address)).completeOnTimeout(null, 10, java.util.concurrent.TimeUnit.SECONDS));
        List<Holding> out = new ArrayList<>();
        boolean any = false;
        for (CompletableFuture<List<Holding>> p : parts) {
            List<Holding> h = p.join();
            if (h != null) {
                any = true;
                out.addAll(h);
            }
        }
        return any ? out : null;
    }

    private List<Holding> erc20(String address) {
        String owner = "000000000000000000000000" + address.substring(2).toLowerCase(Locale.ROOT);
        List<Map<String, Object>> batch = new ArrayList<>();
        for (int i = 0; i < ERC20.size(); i++) {
            batch.add(Map.of("jsonrpc", "2.0", "id", i, "method", "eth_call",
                    "params", List.of(Map.of("to", ERC20.get(i).address(), "data", "0x70a08231" + owner), "latest")));
        }
        for (String url : EVM_NETWORKS.get(0).rpc()) {
            JsonNode r = post(url, batch);
            if (r == null || !r.isArray()) continue;
            List<Holding> out = new ArrayList<>();
            for (JsonNode n : r) {
                int i = n.path("id").asInt(-1);
                BigInteger v = hex(n.path("result").asText(null));
                if (i >= 0 && i < ERC20.size() && v != null) out.add(token(ERC20.get(i), v, "Ethereum"));
            }
            return out;
        }
        return null;
    }

    /** Several accounts for the same token (normal on Solana) count as one holding. */
    private static List<Holding> merge(List<Holding> list) {
        Map<String, Holding> byCoin = new LinkedHashMap<>();
        for (Holding h : list) {
            byCoin.merge(h.coinId() + "|" + h.network(), h, (a, b) -> new Holding(a.coinId(), a.symbol(), a.network(), a.amount().add(b.amount())));
        }
        return new ArrayList<>(byCoin.values());
    }

    private static List<Holding> one(Chain chain, BigInteger units, int decimals) {
        return units == null ? null : List.of(new Holding(chain.coinId, chain.symbol, chain.label, scale(units, decimals)));
    }

    private static Holding token(Token t, BigInteger raw, String network) {
        return new Holding(t.coinId(), t.symbol(), network, scale(raw, t.decimals()));
    }

    static BigDecimal scale(BigInteger units, int decimals) {
        return new BigDecimal(units).movePointLeft(decimals).setScale(10, RoundingMode.DOWN).stripTrailingZeros();
    }

    static BigInteger hex(String s) {
        if (s == null || !s.matches("^0x[0-9a-fA-F]{1,64}$")) return null;
        return new BigInteger(s.substring(2), 16);
    }

    /** A whole number given as a JSON number or a numeric string, never negative. */
    static BigInteger integer(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) return null;
        String s = n.asText();
        return s.matches("^\\d{1,40}$") ? new BigInteger(s) : null;
    }

    private static BigInteger units(JsonNode n, String field) {
        return n == null ? null : integer(n.path(field));
    }

    private static Map<String, Object> rpcBody(String method, List<Object> params) {
        return Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params);
    }

    private BigInteger rpc(String url, Object body, Function<JsonNode, BigInteger> read) {
        JsonNode r = post(url, body);
        return r == null || r.has("error") ? null : read.apply(r);
    }

    private JsonNode get(String url) {
        return call(() -> http.getForObject(url, JsonNode.class));
    }

    private JsonNode post(String url, Object body) {
        return call(() -> http.postForObject(url, body, JsonNode.class));
    }

    private static JsonNode call(Supplier<JsonNode> f) {
        try {
            return f.get();
        } catch (RestClientException e) {
            return null;
        }
    }

    private static Map<String, Token> map(Token... tokens) {
        Map<String, Token> m = new LinkedHashMap<>();
        for (Token t : tokens) m.put(t.address(), t);
        return Map.copyOf(m);
    }
}
