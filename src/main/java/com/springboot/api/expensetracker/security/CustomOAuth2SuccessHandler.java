package com.springboot.api.expensetracker.security;

import com.springboot.api.expensetracker.model.UserModel;
import com.springboot.api.expensetracker.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriUtils;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * After Google login, creates/finds the user and redirects to the frontend with a one-time code in the URL
 * fragment (fragments are never sent to servers or written to access logs). See {@link OAuthLoginCodes}.
 */
@Component
public class CustomOAuth2SuccessHandler implements AuthenticationSuccessHandler {

    private static final Logger log = LoggerFactory.getLogger(CustomOAuth2SuccessHandler.class);

    private final AuthService authService;
    private final OAuthLoginCodes oauthCodes;
    private final String frontendUrl;
    private final String successPath;
    private final String failurePath;

    // Lazy avoids a circular dependency between SecurityConfig and the services.
    public CustomOAuth2SuccessHandler(@Lazy AuthService authService,
                                      OAuthLoginCodes oauthCodes,
                                      @Value("${app.frontend.url}") String frontendUrl,
                                      @Value("${app.frontend.oauth2-success-path:/oauth2/success}") String successPath,
                                      @Value("${app.frontend.oauth2-failure-path:/login?error=oauth}") String failurePath) {
        this.authService = authService;
        this.oauthCodes = oauthCodes;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.successPath = successPath;
        this.failurePath = failurePath;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request,
                                        HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        OAuth2User principal = (OAuth2User) authentication.getPrincipal();
        String email = principal.getAttribute("email");
        Object verified = principal.getAttribute("email_verified");

        // Never link or create an account from an email the provider has not verified.
        if (email == null || email.isBlank() || Boolean.FALSE.equals(verified)) {
            log.warn("OAuth login rejected: missing or unverified email");
            response.sendRedirect(frontendUrl + failurePath);
            return;
        }

        UserModel user = authService.handleOAuthLogin(email, principal.getAttribute("name"),
                principal.getAttribute("picture"));

        // Only a one-minute, single-use code goes in the URL; the frontend trades it for cookies.
        String redirect = frontendUrl + successPath + "#code=" + enc(oauthCodes.issue(user.getEmail()));
        response.sendRedirect(redirect);
    }

    private static String enc(String value) {
        return UriUtils.encodeQueryParam(value, StandardCharsets.UTF_8);
    }
}
