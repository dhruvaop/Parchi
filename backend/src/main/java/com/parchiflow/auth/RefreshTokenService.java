package com.parchiflow.auth;

import com.parchiflow.auth.AuthDtos.RefreshResponse;
import com.parchiflow.auth.AuthDtos.ShopDto;
import com.parchiflow.auth.AuthDtos.UserDto;
import com.parchiflow.security.JwtService;
import com.parchiflow.shop.ShopService;
import com.parchiflow.util.Hashes;
import com.parchiflow.web.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Opaque refresh tokens. The raw value is returned once, in the Set-Cookie header, and only its hash is stored. */
@Service
public class RefreshTokenService {
    private static final SecureRandom RNG = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final JwtService jwt;

    public RefreshTokenService(JdbcTemplate jdbc, JwtService jwt) {
        this.jdbc = jdbc;
        this.jwt = jwt;
    }

    public record Issued(RefreshResponse body, String rawToken) {}

    public record Fresh(String refreshRaw, String xsrfRaw) {}

    /** New family. The raw values are returned once and only their hashes are stored. */
    @Transactional
    public Fresh issueFamily(long userId, Long shopId) {
        String refreshRaw = newRaw();
        String xsrfRaw = newRaw();
        jdbc.update("INSERT INTO refresh_tokens (user_id, shop_id, family_id, token_hash, xsrf_hash, expires_at) VALUES (?, ?, ?, ?, ?, ?)",
                userId, shopId, UUID.randomUUID().toString(), Hashes.sha256Hex(refreshRaw), Hashes.sha256Hex(xsrfRaw),
                OffsetDateTime.now().plus(RefreshCookie.MAX_AGE));
        return new Fresh(refreshRaw, xsrfRaw);
    }

    /**
     * Empty means the token was already used or revoked and the family has been revoked.
     * Returning empty (instead of throwing) commits that revoke.
     */
    @Transactional
    public Optional<Issued> rotate(String raw, String xsrf) {
        String hash = Hashes.sha256Hex(raw);
        record Row(long id, long userId, Long shopId, String family, String xsrfHash, OffsetDateTime expires, OffsetDateTime revoked, OffsetDateTime rotated) {}
        List<Row> rows = jdbc.query(
                "SELECT id, user_id, shop_id, family_id, xsrf_hash, expires_at, revoked_at, rotated_at FROM refresh_tokens WHERE token_hash = ? FOR UPDATE",
                (rs, i) -> new Row(rs.getLong("id"), rs.getLong("user_id"), (Long) rs.getObject("shop_id"), rs.getString("family_id"),
                        rs.getString("xsrf_hash").trim(), rs.getObject("expires_at", OffsetDateTime.class),
                        rs.getObject("revoked_at", OffsetDateTime.class), rs.getObject("rotated_at", OffsetDateTime.class)),
                hash);
        if (rows.isEmpty()) throw unauthorized();
        Row row = rows.get(0);
        if (!sameHash(Hashes.sha256Hex(xsrf == null ? "" : xsrf), row.xsrfHash())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Origin not allowed");
        }
        if (row.revoked() != null || row.rotated() != null) {
            revokeFamily(row.family());
            return Optional.empty();
        }
        if (row.expires().isBefore(OffsetDateTime.now())) throw unauthorized();
        int claimed = jdbc.update(
                "UPDATE refresh_tokens SET rotated_at = CURRENT_TIMESTAMP WHERE id = ? AND rotated_at IS NULL AND revoked_at IS NULL",
                row.id());
        if (claimed != 1) {
            revokeFamily(row.family());
            return Optional.empty();
        }
        String next = newRaw();
        jdbc.update("INSERT INTO refresh_tokens (user_id, shop_id, family_id, token_hash, xsrf_hash, expires_at) VALUES (?, ?, ?, ?, ?, ?)",
                row.userId(), row.shopId(), row.family(), Hashes.sha256Hex(next), row.xsrfHash(), row.expires());
        return Optional.of(new Issued(session(row.userId()), next));
    }

    /** Logout revokes the presented token's family. A missing cookie is a no-op. */
    @Transactional
    public void logout(String raw) {
        if (raw == null || raw.isBlank()) return;
        List<String> families = jdbc.queryForList("SELECT family_id FROM refresh_tokens WHERE token_hash = ?", String.class, Hashes.sha256Hex(raw));
        if (!families.isEmpty()) revokeFamily(families.get(0));
    }

    public RefreshResponse session(long userId) {
        record User(long id, String name, String phone, String email, String role) {}
        List<User> users = jdbc.query(
                "SELECT id, full_name, phone, email, role FROM users WHERE id = ? AND role IN ('SHOPKEEPER', 'CUSTOMER')",
                (rs, i) -> new User(rs.getLong("id"), rs.getString("full_name"), rs.getString("phone"), rs.getString("email"), rs.getString("role")),
                userId);
        if (users.isEmpty()) throw unauthorized();
        User u = users.get(0);
        UserDto user = new UserDto(u.id(), u.name(), u.phone(), u.email(), u.role());
        ShopDto shop = null;
        if ("SHOPKEEPER".equals(u.role())) {
            List<ShopDto> shops = jdbc.query(ShopService.SELECT + "WHERE owner_user_id = ?", ShopService.MAPPER, userId);
            if (shops.isEmpty()) throw unauthorized();
            shop = shops.get(0);
        }
        return new RefreshResponse(jwt.issue(userId, u.role()), jwt.ttlSeconds(), u.role(), user, shop);
    }

    private void revokeFamily(String familyId) {
        jdbc.update("UPDATE refresh_tokens SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP) WHERE family_id = ?", familyId);
    }

    private static boolean sameHash(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static String newRaw() {
        byte[] buf = new byte[32];
        RNG.nextBytes(buf);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf);
    }

    private static ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, "Authentication required");
    }
}
