package com.springboot.api.expensetracker.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;

/**
 * Keeps the sign-in tokens in HttpOnly cookies, so JavaScript on the page (including an injected script) can't read them.
 *
 * <ul>
 *   <li>{@code session}: the session ID, sent with every {@code /api} request. Lasts 2 hours by default.</li>
 *   <li>{@code refresh}: the refresh ID, sent only to {@code /api/auth}, where refresh and logout live. 30 days.</li>
 * </ul>
 *
 * Because the browser now sends these cookies by itself, state-changing requests also need a CSRF token
 * (see {@link SecurityConfig}).
 */
@Component
public class AuthCookies {

    public static final String SESSION_COOKIE = "session";
    public static final String REFRESH_COOKIE = "refresh";
    private static final String SESSION_PATH = "/api";
    private static final String REFRESH_PATH = "/api/auth";

    private final boolean secure;
    private final String sameSite;
    private final SessionService sessionService;

    public AuthCookies(@Value("${app.auth.cookie.secure:true}") boolean secure,
                       @Value("${app.auth.cookie.same-site:Lax}") String sameSite,
                       SessionService sessionService) {
        this.secure = secure;
        this.sameSite = sameSite;
        this.sessionService = sessionService;
    }

    /** Hands the browser both IDs. Each cookie lives exactly as long as its ID does on the server. */
    public void write(HttpServletResponse response, SessionService.Tokens tokens) {
        add(response, SESSION_COOKIE, tokens.sessionId(), SESSION_PATH, sessionService.sessionTtl());
        add(response, REFRESH_COOKIE, tokens.refreshId(), REFRESH_PATH, sessionService.refreshTtl());
    }

    /** Signs the browser out: an empty cookie with no lifetime tells it to delete the old one. */
    public void clear(HttpServletResponse response) {
        add(response, SESSION_COOKIE, "", SESSION_PATH, Duration.ZERO);
        add(response, REFRESH_COOKIE, "", REFRESH_PATH, Duration.ZERO);
    }

    /** The value of the named cookie, or null when the request doesn't carry it. */
    public static String read(HttpServletRequest request, String name) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (name.equals(cookie.getName()) && !cookie.getValue().isBlank()) {
                return cookie.getValue();
            }
        }
        return null;
    }

    public static boolean hasSessionCookie(HttpServletRequest request) {
        return read(request, SESSION_COOKIE) != null || read(request, REFRESH_COOKIE) != null;
    }

    private void add(HttpServletResponse response, String name, String value, String path, Duration maxAge) {
        ResponseCookie cookie = ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(sameSite)
                .path(path)
                .maxAge(maxAge)
                .build();
        response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());
    }
}
