package com.springboot.api.expensetracker.security;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Finds the client address to rate limit on.
 *
 * <p>Each proxy APPENDS the address it saw to X-Forwarded-For, so everything on the left can be typed by the
 * client and only the right-hand end is trustworthy. We walk from the right, skipping private addresses (our own
 * load balancer) and then {@code trustedPublicProxies} public ones (a CDN in front of the host).
 * Setting that number too low makes clients share a limit; it never lets a client choose its own key.
 */
public class ClientIpResolver {

    private static final Pattern PRIVATE = Pattern.compile(
            "^(10\\.|127\\.|192\\.168\\.|169\\.254\\.|172\\.(1[6-9]|2\\d|3[01])\\.|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\.|::1$|f[cd][0-9a-f]{2}:|fe80:).*",
            Pattern.CASE_INSENSITIVE);

    private final int trustedPublicProxies;

    public ClientIpResolver(int trustedPublicProxies) {
        this.trustedPublicProxies = Math.max(0, trustedPublicProxies);
    }

    public String resolve(HttpServletRequest request) {
        HttpServletRequest raw = unwrap(request);
        List<String> chain = new ArrayList<>();
        Enumeration<String> headers = raw.getHeaders("X-Forwarded-For");
        while (headers != null && headers.hasMoreElements()) {
            for (String part : headers.nextElement().split(",")) {
                if (!part.isBlank()) {
                    chain.add(part.trim());
                }
            }
        }
        chain.add(raw.getRemoteAddr());
        Collections.reverse(chain);

        int toSkip = trustedPublicProxies;
        String last = chain.get(0);
        for (String ip : chain) {
            last = ip;
            if (PRIVATE.matcher(ip).matches()) {
                continue;
            }
            if (toSkip-- == 0) {
                return ip;
            }
        }
        return last;
    }

    /** ForwardedHeaderFilter hides the header and substitutes the spoofable leftmost address; look beneath it. */
    private static HttpServletRequest unwrap(HttpServletRequest request) {
        ServletRequest current = request;
        while (current instanceof ServletRequestWrapper wrapper) {
            current = wrapper.getRequest();
        }
        return current instanceof HttpServletRequest http ? http : request;
    }
}
