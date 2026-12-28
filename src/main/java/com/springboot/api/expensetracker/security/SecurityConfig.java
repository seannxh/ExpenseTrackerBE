package com.springboot.api.expensetracker.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.springboot.api.expensetracker.exception.ApiError;
import com.springboot.api.expensetracker.repository.UserRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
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
import org.springframework.security.web.util.matcher.AntPathRequestMatcher;
import org.springframework.web.cors.CorsConfigurationSource;

import java.time.Duration;
import java.util.Map;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private final CustomOAuth2SuccessHandler successHandler;
    private final JwtUtils jwtUtils;
    private final ObjectMapper objectMapper;
    private final String frontendUrl;
    private final String oauthFailurePath;
    private final int authLimit;
    private final int resetLimit;
    private final int chatLimit;
    private final int dealsLimit;
    private final int trustedPublicProxies;
    private final UserRepository userRepository;

    public SecurityConfig(CustomOAuth2SuccessHandler successHandler,
                          JwtUtils jwtUtils,
                          ObjectMapper objectMapper,
                          @Value("${app.frontend.url}") String frontendUrl,
                          @Value("${app.frontend.oauth2-failure-path:/login?error=oauth}") String oauthFailurePath,
                          @Value("${app.security.rate-limit.auth-per-minute:10}") int authLimit,
                          @Value("${app.security.rate-limit.reset-per-minute:5}") int resetLimit,
                          @Value("${app.security.rate-limit.chat-per-minute:20}") int chatLimit,
                          @Value("${app.security.rate-limit.deals-per-minute:5}") int dealsLimit,
                          @Value("${app.security.trusted-public-proxies:0}") int trustedPublicProxies,
                          UserRepository userRepository) {
        this.successHandler = successHandler;
        this.jwtUtils = jwtUtils;
        this.objectMapper = objectMapper;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.oauthFailurePath = oauthFailurePath;
        this.authLimit = authLimit;
        this.resetLimit = resetLimit;
        this.chatLimit = chatLimit;
        this.dealsLimit = dealsLimit;
        this.trustedPublicProxies = trustedPublicProxies;
        this.userRepository = userRepository;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   @Qualifier("corsConfigurationSource") CorsConfigurationSource cors) throws Exception {
        // Filters are created here (not as @Beans) so Boot does not also register them as servlet filters.
        JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtUtils, userRepository);
        RateLimitFilter rateLimitFilter = new RateLimitFilter(rateLimits(), objectMapper, new ClientIpResolver(trustedPublicProxies));

        AuthenticationEntryPoint unauthorized = (req, res, ex) ->
                ApiError.write(res, objectMapper, HttpStatus.UNAUTHORIZED, "Authentication required");
        AccessDeniedHandler forbidden = (req, res, ex) ->
                ApiError.write(res, objectMapper, HttpStatus.FORBIDDEN, "Access denied");
        AuthenticationFailureHandler oauthFailure = (req, res, ex) ->
                res.sendRedirect(frontendUrl + oauthFailurePath);

        http
                .cors(c -> c.configurationSource(cors))
                .csrf(csrf -> csrf.disable())

                // API clients (XHR) must get 401 JSON, not a 302 to Google; only the OAuth routes may redirect.
                .exceptionHandling(ex -> ex
                        .defaultAuthenticationEntryPointFor(unauthorized, new AntPathRequestMatcher("/api/**"))
                        .defaultAuthenticationEntryPointFor(unauthorized, new AntPathRequestMatcher("/actuator/**"))
                        .accessDeniedHandler(forbidden)
                )

                .authorizeHttpRequests(auth -> auth
                        .antMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .antMatchers("/", "/favicon.ico", "/error",
                                "/swagger-ui/**", "/v3/api-docs/**", "/v3/api-docs.yaml",
                                "/actuator/health", "/actuator/health/**",
                                "/oauth2/**", "/login/oauth2/**").permitAll()
                        // Only the credential-less auth endpoints are public; /me, /update, /change-password,
                        // /delete require a valid access token.
                        .antMatchers(HttpMethod.POST,
                                "/api/auth/signup", "/api/auth/login", "/api/auth/refresh", "/api/auth/logout",
                                "/api/auth/forgot-password", "/api/auth/reset-password").permitAll()
                        .anyRequest().authenticated()
                )

                .oauth2Login(oauth2 -> oauth2
                        .successHandler(successHandler)
                        .failureHandler(oauthFailure))

                // JWT first, so the rate limiter knows who is calling.
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(rateLimitFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private Map<String, RateLimiter> rateLimits() {
        Duration minute = Duration.ofMinutes(1);
        RateLimiter auth = new RateLimiter(authLimit, minute);
        RateLimiter reset = new RateLimiter(resetLimit, minute);
        return Map.of(
                "/api/auth/login", auth,
                "/api/auth/signup", new RateLimiter(resetLimit, minute),
                "/api/auth/refresh", new RateLimiter(authLimit * 3, minute),
                "/api/auth/forgot-password", reset,
                "/api/auth/reset-password", new RateLimiter(resetLimit, minute),
                "/api/chat", new RateLimiter(chatLimit, minute),
                "/api/receipts/scan", new RateLimiter(chatLimit, minute),
                "/api/bank/sync", new RateLimiter(chatLimit, minute),
                "/api/bank/link-token", new RateLimiter(chatLimit, minute),
                "/api/deals", new RateLimiter(dealsLimit, minute));
    }
}
