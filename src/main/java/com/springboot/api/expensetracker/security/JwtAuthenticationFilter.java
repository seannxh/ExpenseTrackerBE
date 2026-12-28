package com.springboot.api.expensetracker.security;

import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.servlet.FilterChain;
import javax.servlet.ServletException;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;

/** Authenticates requests carrying a valid access token (Bearer header or HttpOnly cookie); refresh tokens are rejected here. */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtUtils jwtUtils;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtUtils jwtUtils, UserRepository userRepository) {
        this.jwtUtils = jwtUtils;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String rawToken = accessTokenFrom(request);
        boolean alreadySignedIn = SecurityContextHolder.getContext().getAuthentication() != null;

        if (rawToken != null && !alreadySignedIn) {
            try {
                JwtUtils.AccessToken token = jwtUtils.parseAccessToken(rawToken);
                if (!isRevoked(token)) {
                    signIn(token.email(), request);
                }
            } catch (Exception ignored) {
                // Invalid or expired token: stay unauthenticated and let the entry point answer 401.
            }
        }

        filterChain.doFilter(request, response);
    }

    /** A Bearer header wins (API clients and tests); browsers send the HttpOnly access cookie instead. */
    private static String accessTokenFrom(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length());
        }
        return AuthCookies.read(request, AuthCookies.ACCESS_COOKIE);
    }

    /** Bumping the user's token version cuts off access tokens that have not expired yet. */
    private boolean isRevoked(JwtUtils.AccessToken token) {
        return userRepository.findByEmailIgnoreCase(token.email())
                .map(user -> user.tokenVersionOrZero() != token.version())
                .orElse(false);
    }

    private void signIn(String email, HttpServletRequest request) {
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(email, null, Collections.emptyList());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
