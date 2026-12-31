package com.springboot.api.expensetracker.security;

import tools.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.exception.ApiError;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfTokenRequestAttributeHandler;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.web.cors.CorsConfigurationSource;

import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import java.util.Map;
import java.util.Set;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final CustomOAuth2SuccessHandler successHandler;
    private final SessionService sessionService;
    private final ObjectMapper objectMapper;
    private final String frontendUrl;
    private final String oauthFailurePath;
    private final int authLimit;
    private final int resetLimit;
    private final int chatLimit;
    private final int dealsLimit;
    private final int friendRequestLimit;
    private final int messageLimit;
    private final int trustedPublicProxies;
    private final UserRepository userRepository;
    private final JdbcTemplate jdbc;
    private final boolean countInDatabase;

    public SecurityConfig(CustomOAuth2SuccessHandler successHandler,
                          SessionService sessionService,
                          ObjectMapper objectMapper,
                          @Value("${app.frontend.url}") String frontendUrl,
                          @Value("${app.frontend.oauth2-failure-path:/login?error=oauth}") String oauthFailurePath,
                          @Value("${app.security.rate-limit.auth-per-minute:10}") int authLimit,
                          @Value("${app.security.rate-limit.reset-per-minute:5}") int resetLimit,
                          @Value("${app.security.rate-limit.chat-per-minute:20}") int chatLimit,
                          @Value("${app.security.rate-limit.deals-per-minute:5}") int dealsLimit,
                          @Value("${app.security.rate-limit.friend-requests-per-minute:20}") int friendRequestLimit,
                          @Value("${app.security.rate-limit.messages-per-minute:30}") int messageLimit,
                          @Value("${app.security.trusted-public-proxies:0}") int trustedPublicProxies,
                          UserRepository userRepository,
                          JdbcTemplate jdbc,
                          @Value("${app.security.rate-limit.store:database}") String rateLimitStore) {
        this.successHandler = successHandler;
        this.sessionService = sessionService;
        this.objectMapper = objectMapper;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.oauthFailurePath = oauthFailurePath;
        this.authLimit = authLimit;
        this.resetLimit = resetLimit;
        this.chatLimit = chatLimit;
        this.dealsLimit = dealsLimit;
        this.friendRequestLimit = friendRequestLimit;
        this.messageLimit = messageLimit;
        this.trustedPublicProxies = trustedPublicProxies;
        this.userRepository = userRepository;
        this.jdbc = jdbc;
        this.countInDatabase = !"memory".equalsIgnoreCase(rateLimitStore.trim());
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   @Qualifier("corsConfigurationSource") CorsConfigurationSource cors) throws Exception {
        // Filters are created here (not as @Beans) so Boot does not also register them as servlet filters.
        SessionAuthenticationFilter sessionFilter = new SessionAuthenticationFilter(sessionService, userRepository);
        RateLimitFilter rateLimitFilter = new RateLimitFilter(rateLimits(), objectMapper, new ClientIpResolver(trustedPublicProxies));

        AuthenticationEntryPoint unauthorized = (req, res, ex) ->
                ApiError.write(res, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication required");
        AccessDeniedHandler forbidden = (req, res, ex) ->
                ApiError.write(res, objectMapper, HttpStatus.FORBIDDEN, "Access denied");
        AuthenticationFailureHandler oauthFailure = (req, res, ex) ->
                res.sendRedirect(frontendUrl + oauthFailurePath);

        http
                .cors(c -> c.configurationSource(cors))
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfTokens())
                        // The frontend sends the cookie's value as it is. Spring Security otherwise expects a
                        // masked copy of the token in the header and refuses the plain one.
                        .csrfTokenRequestHandler(new CsrfTokenRequestAttributeHandler())
                        .requireCsrfProtectionMatcher(SecurityConfig::needsCsrfCheck))

                // API clients (XHR) must get 401 JSON, not a 302 to Google; only the OAuth routes may redirect.
                .exceptionHandling(ex -> ex
                        .defaultAuthenticationEntryPointFor(unauthorized, PathPatternRequestMatcher.withDefaults().matcher("/api/**"))
                        .defaultAuthenticationEntryPointFor(unauthorized, PathPatternRequestMatcher.withDefaults().matcher("/actuator/**"))
                        .accessDeniedHandler(forbidden)
                )

                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/", "/favicon.ico", "/error",
                                "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml",
                                "/actuator/health", "/actuator/health/**",
                                "/oauth2/**", "/login/oauth2/**").permitAll()
                        // Only the credential-less auth endpoints are public; /me, /update, /change-password,
                        // /delete require a live session.
                        .requestMatchers(HttpMethod.POST,
                                "/api/auth/signup", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
                                "/api/auth/oauth/exchange",
                                "/api/auth/forgot-password", "/api/auth/reset-password").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
                        .anyRequest().authenticated()
                )

                .oauth2Login(oauth2 -> oauth2
                        .successHandler(successHandler)
                        .failureHandler(oauthFailure))

                // Session first, so the rate limiter knows who is calling.
                .addFilterBefore(sessionFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    /**
     * Double-submit CSRF protection: the token sits in a readable XSRF-TOKEN cookie, and the frontend copies it
     * into an X-XSRF-TOKEN header. Another site can make the browser send cookies, but it can't read this one,
     * so it can't fill in the header.
     */
    private static CookieCsrfTokenRepository csrfTokens() {
        CookieCsrfTokenRepository tokens = CookieCsrfTokenRepository.withHttpOnlyFalse();
        tokens.setCookiePath("/");
        return tokens;
    }

    /**
     * Only requests that the browser could have sent on its own need the check: ones that change something and
     * carry a sign-in cookie. A Bearer header can't be added by another site, so those requests are safe.
     */
    private static boolean needsCsrfCheck(HttpServletRequest request) {
        boolean readOnly = SAFE_METHODS.contains(request.getMethod());
        String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
        boolean usesBearer = authorization != null && authorization.startsWith("Bearer ");
        return !readOnly && !usesBearer && AuthCookies.hasSessionCookie(request);
    }

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    /** Refresh is called quietly by the frontend whenever a session expires, so it gets more room than login. */
    private static final int REFRESH_LIMIT_MULTIPLIER = 3;

    /** Requests allowed per minute for each limited path. Every path gets its own counter. */
    private Map<String, RateLimiter> rateLimits() {
        return Map.ofEntries(
                Map.entry("/api/auth/login", perMinute(authLimit)),
                Map.entry("/api/auth/signup", perMinute(resetLimit)),
                Map.entry("/api/auth/refresh", perMinute(authLimit * REFRESH_LIMIT_MULTIPLIER)),
                Map.entry("/api/auth/forgot-password", perMinute(resetLimit)),
                Map.entry("/api/auth/reset-password", perMinute(resetLimit)),
                Map.entry("/api/chat", perMinute(chatLimit)),
                Map.entry("/api/receipts/scan", perMinute(chatLimit)),
                Map.entry("/api/bank/sync", perMinute(chatLimit)),
                Map.entry("/api/bank/link-token", perMinute(chatLimit)),
                Map.entry("/api/deals", perMinute(dealsLimit)),
                Map.entry("/api/friends/requests", perMinute(friendRequestLimit)),
                Map.entry("/api/messages", perMinute(messageLimit)));
    }

    /** Counted in the database by default, so the limit holds across servers. "memory" counts per server. */
    private RateLimiter perMinute(int requests) {
        return countInDatabase
                ? new DatabaseRateLimiter(jdbc, requests, Duration.ofMinutes(1))
                : new InMemoryRateLimiter(requests, Duration.ofMinutes(1));
    }
}
