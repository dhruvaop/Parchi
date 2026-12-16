package com.parchiflow.auth;

import com.parchiflow.audit.AuditService;
import com.parchiflow.auth.AuthDtos.AuthResponse;
import com.parchiflow.auth.AuthDtos.CustomerAuthResponse;
import com.parchiflow.auth.AuthDtos.LoginRequest;
import com.parchiflow.auth.AuthDtos.RegisterRequest;
import com.parchiflow.auth.AuthDtos.ShopDto;
import com.parchiflow.auth.AuthDtos.UserDto;
import com.parchiflow.security.JwtService;
import com.parchiflow.shop.ShopService;
import com.parchiflow.shop.Slugs;
import com.parchiflow.web.ApiException;
import jakarta.annotation.PostConstruct;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    static final int MAX_FAILED = 5;
    static final long LOCK_MINUTES = 15;
    static final String BAD_CREDENTIALS = "Invalid credentials";

    private record UserRow(long id, String fullName, String phone, String email, String hash, String role,
                           int failed, OffsetDateTime lockedUntil) {}

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AuditService audit;
    private String dummyHash; // equalises timing for unknown identifiers

    public AuthService(JdbcTemplate jdbc, PasswordEncoder encoder, JwtService jwt, AuditService audit) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.audit = audit;
    }

    @PostConstruct
    void init() {
        dummyHash = encoder.encode("dummy-password-for-timing-equalisation");
    }

    // ---------------------------------------------------------------- register

    @Transactional
    public AuthResponse register(RegisterRequest r, String ip) {
        String phone = Identifiers.phoneOrNull(r.phone(), "phone");
        String email = Identifiers.emailOrNull(r.email());
        if (phone == null && email == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Provide a 10-digit phone number or an email");
        }
        if (r.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "password: too long (max 72 bytes)");
        }
        String whatsapp = Identifiers.phoneOrNull(r.whatsappPhone(), "whatsappPhone");
        String ownerName = r.ownerName().trim();
        String shopName = r.shopName().trim();
        if (ownerName.isEmpty() || shopName.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "ownerName and shopName must not be blank");
        }

        if ((phone != null && exists("users", "phone", phone)) || (email != null && exists("users", "email", email))) {
            throw new ApiException(HttpStatus.CONFLICT, "An account with these details already exists");
        }

        String slug;
        if (r.shopSlug() != null && !r.shopSlug().isBlank()) {
            slug = Slugs.validate(r.shopSlug());
            if (exists("shops", "shop_slug", slug)) {
                throw new ApiException(HttpStatus.CONFLICT, "That shop link is already taken");
            }
        } else {
            slug = Slugs.slugify(shopName);
            for (int i = 0; i < 5 && exists("shops", "shop_slug", slug); i++) {
                slug = Slugs.withSuffix(Slugs.slugify(shopName));
            }
            if (exists("shops", "shop_slug", slug)) {
                throw new ApiException(HttpStatus.CONFLICT, "Could not generate a shop link, please choose one");
            }
        }

        String hash = encoder.encode(r.password()); // BCrypt cost 12
        long userId = insertUser(ownerName, phone, email, hash, "SHOPKEEPER");
        long shopId = insertReturningId(
                "INSERT INTO shops (owner_user_id, shop_slug, shop_name, whatsapp_number, default_language) VALUES (?, ?, ?, ?, 'en')",
                userId, slug, shopName, whatsapp);

        audit.log(AuditService.AUTH_REGISTER, userId, shopId, ip, Map.of("via", phone != null ? "phone" : "email"));
        return response(userId, ownerName, phone, email);
    }

    // ------------------------------------------------------------------- login

    /** Not @Transactional on purpose: failed-attempt counters and audit rows must persist even though we then throw 401. */
    public AuthResponse login(LoginRequest r, String ip) {
        String identifier = r.identifier().trim();
        boolean isEmail = identifier.contains("@");
        String key = isEmail ? Identifiers.canonicalEmail(identifier) : Identifiers.canonicalPhone(identifier);

        UserRow user = key == null ? null : findUser(isEmail ? "email" : "phone", key);
        boolean tooLong = r.password().getBytes(StandardCharsets.UTF_8).length > 72;

        if (user == null) {
            encoder.matches(tooLong ? "x" : r.password(), dummyHash); // burn the same CPU as a real check
            audit.log(AuditService.AUTH_LOGIN_FAILED, null, null, ip, Map.of("reason", "unknown", "idRef", idRef(identifier)));
            throw unauthorized();
        }

        boolean passwordOk = !tooLong && encoder.matches(r.password(), user.hash());
        boolean locked = user.lockedUntil() != null && user.lockedUntil().isAfter(OffsetDateTime.now());

        if (locked) { // uniform response; lock is not extended and correct passwords are not accepted while locked
            audit.log(AuditService.AUTH_LOGIN_FAILED, user.id(), shopIdOf(user.id()), ip, Map.of("reason", "locked"));
            throw unauthorized();
        }
        if (!passwordOk) {
            recordFailure(user.id(), shopIdOf(user.id()), ip);
            throw unauthorized();
        }
        if (!"SHOPKEEPER".equals(user.role())) {
            audit.log(AuditService.AUTH_LOGIN_FAILED, user.id(), null, ip, Map.of("reason", "wrong_role"));
            throw unauthorized();
        }

        jdbc.update("UPDATE users SET failed_logins = 0, locked_until = NULL WHERE id = ?", user.id());
        audit.log(AuditService.AUTH_LOGIN_SUCCESS, user.id(), shopIdOf(user.id()), ip, null);
        return response(user.id(), user.fullName(), user.phone(), user.email());
    }

    /** Phone login for a single role. A matching password for the other role is a uniform 401 and does not lock the account. */
    public CustomerAuthResponse loginRole(String phone, String password, String role, String ip) {
        boolean tooLong = password == null;
        UserRow user = phone == null ? null : findUser("phone", phone);
        if (user == null) {
            encoder.matches(tooLong ? "x" : password, dummyHash);
            audit.log(AuditService.AUTH_LOGIN_FAILED, null, null, ip, Map.of("reason", "unknown", "role", role));
            throw unauthorized();
        }
        boolean passwordOk = !tooLong && encoder.matches(password, user.hash());
        boolean locked = user.lockedUntil() != null && user.lockedUntil().isAfter(OffsetDateTime.now());
        if (locked) {
            audit.log(AuditService.AUTH_LOGIN_FAILED, user.id(), null, ip, Map.of("reason", "locked", "role", role));
            throw unauthorized();
        }
        if (!passwordOk) {
            recordFailure(user.id(), null, ip);
            throw unauthorized();
        }
        if (!role.equals(user.role())) {
            audit.log(AuditService.AUTH_LOGIN_FAILED, user.id(), null, ip, Map.of("reason", "wrong_role"));
            throw unauthorized();
        }
        jdbc.update("UPDATE users SET failed_logins = 0, locked_until = NULL WHERE id = ?", user.id());
        audit.log(AuditService.AUTH_LOGIN_SUCCESS, user.id(), null, ip, Map.of("role", role));
        return new CustomerAuthResponse(jwt.issue(user.id(), role), jwt.ttlSeconds(),
                new UserDto(user.id(), user.fullName(), user.phone(), user.email(), role));
    }

    public long insertUser(String name, String phone, String email, String passwordHash, String role) {
        return insertReturningId(
                "INSERT INTO users (full_name, phone, email, password_hash, role) VALUES (?, ?, ?, ?, ?)",
                name, phone, email, passwordHash, role);
    }

    public long insertUser(String name, String phone, String passwordHash, String role) {
        return insertUser(name, phone, null, passwordHash, role);
    }

    private void recordFailure(long userId, Long shopId, String ip) {
        jdbc.update("UPDATE users SET failed_logins = failed_logins + 1 WHERE id = ?", userId);
        Integer failed = jdbc.queryForObject("SELECT failed_logins FROM users WHERE id = ?", Integer.class, userId);
        audit.log(AuditService.AUTH_LOGIN_FAILED, userId, shopId, ip, Map.of("reason", "bad_password"));
        if (failed != null && failed >= MAX_FAILED) {
            jdbc.update("UPDATE users SET locked_until = ?, failed_logins = 0 WHERE id = ?",
                    OffsetDateTime.now().plusMinutes(LOCK_MINUTES), userId);
            audit.log(AuditService.AUTH_LOCKOUT, userId, shopId, ip, Map.of("minutes", LOCK_MINUTES));
        }
    }

    // ----------------------------------------------------------------- helpers

    private AuthResponse response(long userId, String ownerName, String phone, String email) {
        ShopDto shop = jdbc.queryForObject(ShopService.SELECT + "WHERE owner_user_id = ?", ShopService.MAPPER, userId);
        return new AuthResponse(jwt.issue(userId, "SHOPKEEPER"), jwt.ttlSeconds(),
                new UserDto(userId, ownerName, phone, email, "SHOPKEEPER"), shop);
    }

    private ApiException unauthorized() {
        return new ApiException(HttpStatus.UNAUTHORIZED, BAD_CREDENTIALS);
    }

    private UserRow findUser(String column, String value) { // column is a fixed literal, never user input
        String sql = "SELECT id, full_name, phone, email, password_hash, role, failed_logins, locked_until FROM users WHERE "
                + ("email".equals(column) ? "email" : "phone") + " = ?";
        List<UserRow> rows = jdbc.query(sql, (rs, i) -> new UserRow(
                rs.getLong("id"), rs.getString("full_name"), rs.getString("phone"), rs.getString("email"),
                rs.getString("password_hash"), rs.getString("role"), rs.getInt("failed_logins"),
                rs.getObject("locked_until", OffsetDateTime.class)), value);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private Long shopIdOf(long userId) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM shops WHERE owner_user_id = ?", Long.class, userId);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private boolean exists(String table, String column, String value) {
        // table/column are internal literals from this class only.
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE " + column + " = ?", Integer.class, value);
        return n != null && n > 0;
    }

    private long insertReturningId(String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[] {"id"});
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) {
            throw new IllegalStateException("No generated key");
        }
        return key.longValue();
    }

    /** Short, non-reversible reference to an identifier for forensics without storing phone/email in the log. */
    static String idRef(String identifier) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(identifier.trim().toLowerCase().getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) sb.append(String.format("%02x", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "na";
        }
    }
}
