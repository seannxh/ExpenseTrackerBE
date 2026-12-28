package com.springboot.api.expensetracker.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.time.Duration;

/**
 * Keeps the sign-in tokens in HttpOnly cookies, so JavaScript on the page (including an injected script) can't read them.
 *
 * <ul>
 *   <li>{@code access_token}: sent with every {@code /api} request.</li>
 *   <li>{@code refresh_token}: sent only to {@code /api/auth}, where refresh and logout live.</li>
 * </ul>
 *
 * Because the browser now sends these cookies by itself, state-changing requests also need a CSRF token
 * (see {@link SecurityConfig}).
 */
@Component
public class AuthCookies {

    public static final String ACCESS_COOKIE = "access_token";
    public static final String REFRESH_COOKIE = "refresh_token";
    private static final String ACCESS_PATH = "/api";
    private static final String REFRESH_PATH = "/api/auth";

    private final boolean secure;
    private final String sameSite;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    public AuthCookies(@Value("${app.auth.cookie.secure:true}") boolean secure,
                       @Value("${app.auth.cookie.same-site:Lax}") String sameSite,
                       @Value("${jwt.access-minutes:120}") long accessMinutes,
                       @Value("${jwt.refresh-days:7}") long refreshDays) {
        this.secure = secure;
        this.sameSite = sameSite;
        this.accessTtl = Duration.ofMinutes(accessMinutes);
        this.refreshTtl = Duration.ofDays(refreshDays);
    }

    public void writeAccess(HttpServletResponse response, String accessToken) {
        add(response, ACCESS_COOKIE, accessToken, ACCESS_PATH, accessTtl);
    }

    public void writeRefresh(HttpServletResponse response, String refreshToken) {
        add(response, REFRESH_COOKIE, refreshToken, REFRESH_PATH, refreshTtl);
    }

    /** Signs the browser out: an empty cookie with no lifetime tells it to delete the old one. */
    public void clear(HttpServletResponse response) {
        add(response, ACCESS_COOKIE, "", ACCESS_PATH, Duration.ZERO);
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
        return read(request, ACCESS_COOKIE) != null || read(request, REFRESH_COOKIE) != null;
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
