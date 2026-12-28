package com.springboot.api.expensetracker.social;

import com.springboot.api.expensetracker.exception.ApiException;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What a username may look like. Usernames are stored lowercase, so "Sean" and "sean" are the same name and
 * uniqueness is case-insensitive.
 */
public final class UsernameRules {

    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 20;
    public static final String TAKEN = "That username is already taken.";

    private static final Pattern ALLOWED = Pattern.compile("^[a-z0-9_]{" + MIN_LENGTH + "," + MAX_LENGTH + "}$");

    /** Names nobody may pick, so no one can pose as the app or its staff, or break a page address. */
    private static final Set<String> RESERVED = Set.of(
            "admin", "administrator", "root", "system", "support", "help", "helpdesk", "staff", "team", "official",
            "moderator", "mod", "mods", "security", "ledgerly", "ledgerlyai", "ledgerly_ai", "ledgerly_team",
            "api", "app", "www", "mail", "email", "null", "undefined", "none", "anonymous", "everyone", "here",
            "me", "you", "user", "users", "settings", "profile", "account", "privacy", "terms", "about", "contact",
            "login", "logout", "signup", "register", "deals", "deal", "friends", "messages", "inbox", "search",
            "feed", "home", "notifications", "billing", "payments", "premium", "test");

    /** Prefixes that would let someone pass as the app or its staff, like "ledgerly_help" or "admin_sean". */
    private static final Set<String> RESERVED_PREFIXES = Set.of("ledgerly", "admin", "moderator", "official");

    private UsernameRules() {
    }

    /** Trims, drops one leading "@" and lowercases. Doesn't check the result. */
    public static String normalize(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        if (s.startsWith("@")) {
            s = s.substring(1);
        }
        return s.toLowerCase(Locale.ROOT);
    }

    /** Returns the normalized username, or throws a 400 that says what's wrong with it. */
    public static String requireValid(String raw) {
        String name = normalize(raw);
        String problem = problemWith(name);
        if (problem != null) {
            throw ApiException.badRequest(problem);
        }
        return name;
    }

    /** Null when {@code normalized} is a username someone may pick; otherwise the reason it isn't. */
    public static String problemWith(String normalized) {
        if (normalized.length() < MIN_LENGTH || normalized.length() > MAX_LENGTH) {
            return "Usernames are " + MIN_LENGTH + " to " + MAX_LENGTH + " characters.";
        }
        if (!ALLOWED.matcher(normalized).matches()) {
            return "Use only letters, numbers and underscores.";
        }
        if (isReserved(normalized)) {
            return "That username isn't available.";
        }
        return null;
    }

    static boolean isReserved(String normalized) {
        return RESERVED.contains(normalized)
                || RESERVED_PREFIXES.stream().anyMatch(normalized::startsWith);
    }

    /**
     * A first guess at a username from the person's name, or the part of their email before the @ when the name is
     * missing. Accents are dropped, anything else that isn't allowed becomes nothing, and the result is cut so a
     * 5-character suffix still fits. Returns a fallback when nothing usable is left.
     */
    public static String baseFrom(String name, String email) {
        String fromName = slug(name == null || name.contains("@") ? null : name);
        String base = fromName.length() >= MIN_LENGTH ? fromName : slug(emailLocalPart(email));
        if (base.length() < MIN_LENGTH || isReserved(base)) {
            base = "user";
        }
        int room = MAX_LENGTH - 5;
        return base.length() > room ? base.substring(0, room) : base;
    }

    private static String emailLocalPart(String email) {
        if (email == null) {
            return null;
        }
        int at = email.indexOf('@');
        String local = at < 0 ? email : email.substring(0, at);
        int plus = local.indexOf('+');
        return plus < 0 ? local : local.substring(0, plus);
    }

    private static String slug(String raw) {
        if (raw == null) {
            return "";
        }
        String ascii = Normalizer.normalize(raw, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        String s = ascii.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s.\\-]+", "_")
                .replaceAll("[^a-z0-9_]", "")
                .replaceAll("_+", "_")
                .replaceAll("^_|_$", "");
        return s;
    }
}
