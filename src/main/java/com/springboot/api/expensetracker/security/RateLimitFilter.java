package com.springboot.api.expensetracker.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.exception.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;

/** Throttles credential-guessing and abuse-prone endpoints per client IP (429 + Retry-After). */
public class RateLimitFilter extends OncePerRequestFilter {

    private final Map<String, RateLimiter> limitersByPath;
    private final ObjectMapper mapper;

    public RateLimitFilter(Map<String, RateLimiter> limitersByPath, ObjectMapper mapper) {
        this.limitersByPath = limitersByPath;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !limitersByPath.containsKey(pathOf(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        RateLimiter limiter = limitersByPath.get(pathOf(request));
        // getRemoteAddr honours X-Forwarded-For when server.forward-headers-strategy is enabled.
        String key = pathOf(request) + "|" + request.getRemoteAddr();
        if (!limiter.tryAcquire(key)) {
            response.setHeader("Retry-After", String.valueOf(limiter.retryAfterSeconds()));
            ApiError.write(response, mapper, HttpStatus.TOO_MANY_REQUESTS,
                    "Too many requests. Please wait a moment and try again.");
            return;
        }
        chain.doFilter(request, response);
    }

    private static String pathOf(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
    }
}
