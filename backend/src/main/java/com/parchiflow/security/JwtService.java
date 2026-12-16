package com.parchiflow.security;

import com.parchiflow.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.regex.Pattern;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Service;

/**
 * HS256-only JWT helper. Rejects: unsigned (alg=none), other algorithms (HS384/HS512/RS*), wrong key, expired,
 * missing `exp`, non-numeric `sub`, a role outside SHOPKEEPER/CUSTOMER, or an audience that does not match that role.
 */
@Service
public class JwtService {

    public static final String AUD_SHOPKEEPER = "parchiflow-shopkeeper";
    public static final String AUD_CUSTOMER = "parchiflow-customer";
    public static final Set<String> ALLOWED_ROLES = Set.of("SHOPKEEPER", "CUSTOMER");
    private static final Pattern NUMERIC_SUB = Pattern.compile("^[1-9][0-9]{0,17}$");

    private final SecretKey key;
    private final Duration ttl;

    public JwtService(AppProperties props) {
        this.key = Keys.hmacShaKeyFor(props.jwt().secret().getBytes(StandardCharsets.UTF_8));
        this.ttl = Duration.ofMinutes(props.jwt().accessTtlMinutes() > 0 ? props.jwt().accessTtlMinutes() : 15);
    }

    public long ttlSeconds() {
        return ttl.toSeconds();
    }

    public String issue(long userId, String role) {
        if (!ALLOWED_ROLES.contains(role)) throw new IllegalArgumentException("role");
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(Long.toString(userId))
                .claim("role", role)
                .audience().add(audienceFor(role)).and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(ttl)))
                .signWith(key, Jwts.SIG.HS256)
                .compact();
    }

    public static String audienceFor(String role) {
        return "CUSTOMER".equals(role) ? AUD_CUSTOMER : AUD_SHOPKEEPER;
    }

    /** Verifies signature, HS256, and mandatory `exp`. @throws JwtException on any failure */
    public Claims parse(String token) {
        Jws<Claims> jws = Jwts.parser().verifyWith(key).build().parseSignedClaims(token); // rejects unsigned & expired
        if (!"HS256".equals(jws.getHeader().getAlgorithm())) {
            throw new JwtException("Unexpected JWT algorithm");
        }
        Claims claims = jws.getPayload();
        if (claims.getExpiration() == null) { // jjwt only checks exp if present
            throw new JwtException("JWT has no exp claim");
        }
        return claims;
    }

    /** Strict `role` + `sub` validation. @return numeric user id @throws JwtException if invalid */
    public long validatedUserId(Claims claims) {
        Object role = claims.get("role");
        if (!(role instanceof String r) || !ALLOWED_ROLES.contains(r)) {
            throw new JwtException("Missing or unknown role");
        }
        java.util.Set<String> aud = claims.getAudience();
        if (aud == null || aud.size() != 1 || !aud.contains(audienceFor(r))) {
            throw new JwtException("Missing or mismatched audience");
        }
        String sub = claims.getSubject();
        if (sub == null || !NUMERIC_SUB.matcher(sub).matches()) {
            throw new JwtException("Invalid sub");
        }
        return Long.parseLong(sub);
    }
}
