package com.springboot.api.expensetracker.security;

import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;

/** Signs a request in when it carries a live session ID: in the HttpOnly session cookie, or as a Bearer header. */
public class SessionAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final SessionService sessionService;
    private final UserRepository userRepository;

    public SessionAuthenticationFilter(SessionService sessionService, UserRepository userRepository) {
        this.sessionService = sessionService;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        boolean alreadySignedIn = SecurityContextHolder.getContext().getAuthentication() != null;
        if (!alreadySignedIn) {
            sessionService.userIdFor(sessionIdFrom(request))
                    .flatMap(userRepository::findById)
                    .ifPresent(user -> signIn(user.getEmail(), request));
        }
        // No session, or one that ran out: stay signed out and let the entry point answer 401.
        filterChain.doFilter(request, response);
    }

    /** Browsers send the cookie; scripts and tests can send the same session ID as a Bearer header. */
    private static String sessionIdFrom(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            return header.substring(BEARER_PREFIX.length());
        }
        return AuthCookies.read(request, AuthCookies.SESSION_COOKIE);
    }

    private static void signIn(String email, HttpServletRequest request) {
        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(email, null, Collections.emptyList());
        authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
        SecurityContextHolder.getContext().setAuthentication(authentication);
    }
}
