package com.springboot.api.expensetracker.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Duration;
import java.util.Date;
import java.util.UUID;

/** Issues and parses signed JWTs. Access and refresh tokens carry a "typ" claim so one cannot stand in for the other. */
@Component
public class JwtUtils {

    public static final String TYPE_CLAIM = "typ";
    public static final String VERSION_CLAIM = "ver";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    private final Key key;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    @Autowired
    public JwtUtils(@Value("${jwt.secret}") String jwtSecret,
                    @Value("${jwt.access-minutes:120}") long accessMinutes,
                    @Value("${jwt.refresh-days:7}") long refreshDays) {
        byte[] keyBytes = jwtSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < 64) {
            // HS512 needs a 512-bit key; fail at startup with a clear (secret-free) message.
            throw new IllegalStateException("jwt.secret (JWT_SECRET) must be at least 64 characters long");
        }
        this.key = new SecretKeySpec(keyBytes, "HmacSHA512");
        this.accessTtl = Duration.ofMinutes(accessMinutes);
        this.refreshTtl = Duration.ofDays(refreshDays);
    }

    public JwtUtils(String jwtSecret) {
        this(jwtSecret, 120, 7);
    }

    public String generateToken(String email) {
        return generateToken(email, 0);
    }

    public String generateToken(String email, int version) {
        return build(email, ACCESS, accessTtl, null, version);
    }

    public String generateRefreshToken(String email) {
        // jti guarantees two refresh tokens issued in the same second still differ.
        return build(email, REFRESH, refreshTtl, UUID.randomUUID().toString(), 0);
    }

    public Duration getRefreshTtl() {
        return refreshTtl;
    }

    private String build(String email, String type, Duration ttl, String jti, int version) {
        long now = System.currentTimeMillis();
        var builder = Jwts.builder()
                .setSubject(email)
                .claim(TYPE_CLAIM, type)
                .claim(VERSION_CLAIM, version)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + ttl.toMillis()));
        if (jti != null) {
            builder.setId(jti);
        }
        return builder.signWith(key, SignatureAlgorithm.HS512).compact();
    }

    /** Returns the subject if the token is valid, unexpired and of the expected type; otherwise throws. */
    public String parseSubject(String token, String expectedType) {
        return parseClaims(token, expectedType).getSubject();
    }

    /** Who an access token belongs to, and the user's token version when it was issued. */
    public record AccessToken(String email, int version) {
    }

    /**
     * Reads a valid, unexpired access token in one pass; otherwise throws.
     * Tokens from before versions existed count as version 0.
     */
    public AccessToken parseAccessToken(String token) {
        Claims claims = parseClaims(token, ACCESS);
        Integer version = claims.get(VERSION_CLAIM, Integer.class);
        return new AccessToken(claims.getSubject(), version == null ? 0 : version);
    }

    private Claims parseClaims(String token, String expectedType) {
        Claims claims = Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
        if (!expectedType.equals(claims.get(TYPE_CLAIM, String.class)) || claims.getSubject() == null) {
            throw new JwtException("Wrong token type");
        }
        return claims;
    }
}
