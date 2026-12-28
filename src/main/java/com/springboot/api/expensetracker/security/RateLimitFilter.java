package com.springboot.api.expensetracker.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.exception.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;

/** Throttles credential-guessing and abuse-prone endpoints (429 + Retry-After): per signed-in user where there is one, per client IP on the auth endpoints. */
public class RateLimitFilter extends OncePerRequestFilter {

    private final Map<String, RateLimiter> limitersByPath;
    private final ObjectMapper mapper;
    private final ClientIpResolver clientIp;

    public RateLimitFilter(Map<String, RateLimiter> limitersByPath, ObjectMapper mapper, ClientIpResolver clientIp) {
        this.limitersByPath = limitersByPath;
        this.mapper = mapper;
        this.clientIp = clientIp;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !limitersByPath.containsKey(pathOf(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimiter limiter = limitersByPath.get(pathOf(request));
        String key = pathOf(request) + "|" + callerOf(request);
        if (!limiter.tryAcquire(key)) {
            response.setHeader("Retry-After", String.valueOf(limiter.retryAfterSeconds()));
            ApiError.write(response, mapper, HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Please wait a moment and try again.");
            return;
        }
        chain.doFilter(request, response);
    }

    private String callerOf(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        // Auth endpoints always count per IP: being signed in must not buy extra password guesses.
        if (auth != null && !pathOf(request).startsWith("/api/auth/")) {
            return "user:" + auth.getName();
        }
        return "ip:" + clientIp.resolve(request);
    }

    private static String pathOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
