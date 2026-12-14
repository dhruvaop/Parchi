package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.parchiflow.config.AppProperties;
import com.parchiflow.security.JwtService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;

/** Pure unit tests of the strict JWT rules (no Spring context). */
class JwtServiceTest {

    static final String SECRET = "unit-test-throwaway-key-0123456789-abcdefghijklmnop";
    static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
    final JwtService jwt = new JwtService(new AppProperties(new AppProperties.Jwt(SECRET, 15), null, null, null, null));

    private JwtBuilder base() {
        return Jwts.builder().subject("42").claim("role", "SHOPKEEPER");
    }

    private Date inOneMinute() {
        return new Date(System.currentTimeMillis() + 60_000);
    }

    @Test
    void issuedTokenRoundTrips() {
        Claims c = jwt.parse(jwt.issue(42, "SHOPKEEPER"));
        assertThat(jwt.validatedUserId(c)).isEqualTo(42L);
        assertThat(c.getExpiration()).isNotNull();
    }

    @Test
    void tokenWithoutExpIsRejected() {
        String noExp = base().signWith(KEY, Jwts.SIG.HS256).compact();
        assertThatThrownBy(() -> jwt.parse(noExp)).isInstanceOf(JwtException.class).hasMessageContaining("exp");
    }

    @Test
    void expiredTokenIsRejected() {
        String expired = base().expiration(new Date(System.currentTimeMillis() - 1000)).signWith(KEY, Jwts.SIG.HS256).compact();
        assertThatThrownBy(() -> jwt.parse(expired)).isInstanceOf(JwtException.class);
    }

    @Test
    void otherHmacAlgorithmsAreRejectedHs256Pinned() {
        // A real 48-byte base64 secret (64 chars) is long enough to sign HS384/HS512 too: only HS256 may be accepted.
        String longSecret = "unit-test-throwaway-key-0123456789-abcdefghijklmnopqrstuvwxyz-0123456789";
        SecretKey longKey = Keys.hmacShaKeyFor(longSecret.getBytes(StandardCharsets.UTF_8));
        JwtService strict = new JwtService(new AppProperties(new AppProperties.Jwt(longSecret, 15), null, null, null, null));
        String hs512 = base().expiration(inOneMinute()).signWith(longKey, Jwts.SIG.HS512).compact();
        String hs384 = base().expiration(inOneMinute()).signWith(longKey, Jwts.SIG.HS384).compact();
        String hs256 = base().expiration(inOneMinute()).signWith(longKey, Jwts.SIG.HS256).compact();
        assertThatThrownBy(() -> strict.parse(hs512)).isInstanceOf(JwtException.class).hasMessageContaining("algorithm");
        assertThatThrownBy(() -> strict.parse(hs384)).isInstanceOf(JwtException.class).hasMessageContaining("algorithm");
        assertThat(strict.parse(hs256).getSubject()).isEqualTo("42");
    }

    @Test
    void unsignedTokenIsRejected() {
        String none = base().expiration(inOneMinute()).compact();
        assertThatThrownBy(() -> jwt.parse(none)).isInstanceOf(JwtException.class);
    }

    @Test
    void missingRoleIsRejected() {
        String t = Jwts.builder().subject("42").expiration(inOneMinute()).signWith(KEY, Jwts.SIG.HS256).compact();
        Claims c = jwt.parse(t);
        assertThatThrownBy(() -> jwt.validatedUserId(c)).isInstanceOf(JwtException.class).hasMessageContaining("role");
    }

    @Test
    void unknownOrNonStringRolesAreRejected() {
        for (Object role : new Object[] {"ADMIN", "CUSTOMER", "shopkeeper", "", 1, java.util.List.of("SHOPKEEPER")}) {
            String t = Jwts.builder().subject("42").claim("role", role).expiration(inOneMinute()).signWith(KEY, Jwts.SIG.HS256).compact();
            Claims c = jwt.parse(t);
            assertThatThrownBy(() -> jwt.validatedUserId(c)).as("role=%s", role).isInstanceOf(JwtException.class);
        }
    }

    @Test
    void missingOrNonNumericSubIsRejected() {
        for (String sub : new String[] {null, "", "abc", "1 OR 1=1", "-1", "0", "01", "4.2", "1e3", "99999999999999999999"}) {
            JwtBuilder b = Jwts.builder().claim("role", "SHOPKEEPER").expiration(inOneMinute());
            if (sub != null) b.subject(sub);
            Claims c = jwt.parse(b.signWith(KEY, Jwts.SIG.HS256).compact());
            assertThatThrownBy(() -> jwt.validatedUserId(c)).as("sub=%s", sub).isInstanceOf(JwtException.class);
        }
    }
}
