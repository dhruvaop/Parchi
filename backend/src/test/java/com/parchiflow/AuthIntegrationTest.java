package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private int audits(String event, Long userId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE event_type = ? AND user_id = ?", Integer.class, event, userId);
    }

    @Test
    void registerCreatesUserAndShopAndReturns201WithToken() throws Exception {
        String phone = TestData.phone();
        var body = TestData.registerBody(phone);
        body.put("shopName", "Sharma General Store");
        body.put("whatsappPhone", "+91 98765 43210");
        TestData.post(mvc, "/api/auth/register", body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.expiresInSeconds").value(900))
                .andExpect(jsonPath("$.user.role").value("SHOPKEEPER"))
                .andExpect(jsonPath("$.user.phone").value(phone))
                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                .andExpect(jsonPath("$.shop.shopSlug").value("sharma-general-store"))
                .andExpect(jsonPath("$.shop.whatsappPhone").value("9876543210"))
                .andExpect(jsonPath("$.shop.defaultLanguage").value("en"));
    }

    @Test
    void passwordIsStoredAsBcryptCost12() throws Exception {
        String phone = TestData.phone();
        TestData.register(mvc, TestData.registerBody(phone));
        String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE phone = ?", String.class, phone);
        assertThat(hash).startsWith("$2a$12$");
        assertThat(new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().matches(TestData.PASSWORD, hash)).isTrue();
        assertThat(hash).doesNotContain(TestData.PASSWORD);
    }

    @Test
    void registerWithEmailOnlyWorks() throws Exception {
        var body = TestData.registerBody("x");
        body.remove("phone");
        body.put("email", "  Owner.MixedCase" + System.nanoTime() + "@Example.com ");
        TestData.post(mvc, "/api/auth/register", body)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.user.phone").doesNotExist())
                .andExpect(jsonPath("$.user.email").value(((String) body.get("email")).trim().toLowerCase()));
    }

    @Test
    void duplicatePhoneAndEmailAreRejectedWith409() throws Exception {
        String phone = TestData.phone();
        TestData.register(mvc, TestData.registerBody(phone));
        TestData.post(mvc, "/api/auth/register", TestData.registerBody(phone))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
        // same number written differently is still the same account
        TestData.post(mvc, "/api/auth/register", TestData.registerBody("+91" + phone)).andExpect(status().isConflict());

        String email = TestData.email();
        var b1 = TestData.registerBody("x"); b1.remove("phone"); b1.put("email", email);
        TestData.post(mvc, "/api/auth/register", b1).andExpect(status().isCreated());
        var b2 = TestData.registerBody("x"); b2.remove("phone"); b2.put("email", email.toUpperCase());
        TestData.post(mvc, "/api/auth/register", b2).andExpect(status().isConflict());
    }

    @Test
    void duplicateSlugRejectedWhenExplicitAndAutoSuffixedWhenGenerated() throws Exception {
        var a = TestData.registerBody(TestData.phone());
        a.put("shopSlug", "unique-slug-one");
        TestData.post(mvc, "/api/auth/register", a).andExpect(status().isCreated());

        var b = TestData.registerBody(TestData.phone());
        b.put("shopSlug", "Unique-Slug-One"); // case-insensitive collision
        TestData.post(mvc, "/api/auth/register", b).andExpect(status().isConflict());

        var c = TestData.registerBody(TestData.phone());
        c.put("shopName", "Dup Auto Name");
        TestData.post(mvc, "/api/auth/register", c).andExpect(status().isCreated());
        var d = TestData.registerBody(TestData.phone());
        d.put("shopName", "Dup Auto Name");
        TestData.post(mvc, "/api/auth/register", d).andExpect(status().isCreated())
                .andExpect(jsonPath("$.shop.shopSlug").value(org.hamcrest.Matchers.matchesPattern("^dup-auto-name-[a-z0-9]{4}$")));
    }

    @Test
    void registerValidation() throws Exception {
        var shortPw = TestData.registerBody(TestData.phone());
        shortPw.put("password", "short");
        TestData.post(mvc, "/api/auth/register", shortPw).andExpect(status().isBadRequest());

        var badPhone = TestData.registerBody("12345");
        TestData.post(mvc, "/api/auth/register", badPhone).andExpect(status().isBadRequest());

        var noContact = TestData.registerBody("x"); noContact.remove("phone");
        TestData.post(mvc, "/api/auth/register", noContact).andExpect(status().isBadRequest());

        var badSlug = TestData.registerBody(TestData.phone());
        for (String s : new String[] {"ab", "-abc", "abc-", "has space", "UPPER_case", "a/b/c", "admin", "x".repeat(60)}) {
            badSlug.put("shopSlug", s);
            TestData.post(mvc, "/api/auth/register", badSlug).andExpect(status().isBadRequest());
        }

        var badEmail = TestData.registerBody("x"); badEmail.remove("phone"); badEmail.put("email", "not-an-email");
        TestData.post(mvc, "/api/auth/register", badEmail).andExpect(status().isBadRequest());

        var ctrl = TestData.registerBody(TestData.phone());
        ctrl.put("shopName", "Evil\nName");
        TestData.post(mvc, "/api/auth/register", ctrl).andExpect(status().isBadRequest());

        var unknownField = TestData.registerBody(TestData.phone());
        unknownField.put("role", "ADMIN");   // privilege escalation attempt
        TestData.post(mvc, "/api/auth/register", unknownField).andExpect(status().isBadRequest());
        var shopIdField = TestData.registerBody(TestData.phone());
        shopIdField.put("shopId", 1);
        TestData.post(mvc, "/api/auth/register", shopIdField).andExpect(status().isBadRequest());
    }

    @Test
    void roleIsAlwaysShopkeeper() throws Exception {
        String phone = TestData.phone();
        TestData.register(mvc, TestData.registerBody(phone));
        assertThat(jdbc.queryForObject("SELECT role FROM users WHERE phone = ?", String.class, phone)).isEqualTo("SHOPKEEPER");
    }

    @Test
    void loginSuccessWithPhoneAndEmailAndResetsCounter() throws Exception {
        String phone = TestData.phone();
        JsonNode reg = TestData.register(mvc, TestData.registerBody(phone));
        long uid = reg.get("user").get("id").asLong();

        TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", "wrong-password-1")).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT failed_logins FROM users WHERE id = ?", Integer.class, uid)).isEqualTo(1);

        TestData.post(mvc, "/api/auth/login", Map.of("identifier", "+91 " + phone, "password", TestData.PASSWORD))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.shop.id").value(reg.get("shop").get("id").asLong()));
        assertThat(jdbc.queryForObject("SELECT failed_logins FROM users WHERE id = ?", Integer.class, uid)).isZero();

        String email = TestData.email();
        var b = TestData.registerBody("x"); b.remove("phone"); b.put("email", email);
        TestData.register(mvc, b);
        TestData.post(mvc, "/api/auth/login", Map.of("identifier", email.toUpperCase(), "password", TestData.PASSWORD))
                .andExpect(status().isOk());
    }

    @Test
    void loginFailuresAreUniformNoAccountEnumeration() throws Exception {
        String phone = TestData.phone();
        TestData.register(mvc, TestData.registerBody(phone));

        String wrongPw = TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", "nope-nope-nope"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownUser = TestData.post(mvc, "/api/auth/login", Map.of("identifier", TestData.phone(), "password", "nope-nope-nope"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String unknownEmail = TestData.post(mvc, "/api/auth/login", Map.of("identifier", "ghost@example.com", "password", "nope-nope-nope"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
        String garbage = TestData.post(mvc, "/api/auth/login", Map.of("identifier", "'; DROP TABLE users;--", "password", "nope-nope-nope"))
                .andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();

        for (String body : new String[] {unknownUser, unknownEmail, garbage}) {
            assertThat(strip(body)).isEqualTo(strip(wrongPw));
        }
        assertThat(wrongPw).contains("Invalid credentials");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM users", Integer.class)).isGreaterThan(0); // table still there
    }

    /** Remove the volatile timestamp so bodies can be compared. */
    private static String strip(String json) {
        return json.replaceAll("\"timestamp\":\"[^\"]*\",?", "");
    }

    @Test
    void fiveFailuresLockAccountForFifteenMinutesAndCorrectPasswordIsRefusedWhileLocked() throws Exception {
        String phone = TestData.phone();
        long uid = TestData.register(mvc, TestData.registerBody(phone)).get("user").get("id").asLong();

        for (int i = 0; i < 5; i++) {
            TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", "wrong-password-" + i)).andExpect(status().isUnauthorized());
        }
        var lockedUntil = jdbc.queryForObject("SELECT locked_until FROM users WHERE id = ?", java.time.OffsetDateTime.class, uid);
        assertThat(lockedUntil).isNotNull();
        long mins = java.time.Duration.between(java.time.OffsetDateTime.now(), lockedUntil).toMinutes();
        assertThat(mins).isBetween(13L, 15L);
        assertThat(audits("AUTH_LOCKOUT", uid)).isEqualTo(1);

        // Correct password is still refused with the SAME uniform 401 while locked.
        TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", TestData.PASSWORD))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid credentials"));

        // Lock expiry (simulate by moving locked_until into the past) -> login works and clears state.
        jdbc.update("UPDATE users SET locked_until = ? WHERE id = ?", java.time.OffsetDateTime.now().minusMinutes(1), uid);
        TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", TestData.PASSWORD)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT locked_until FROM users WHERE id = ?", java.time.OffsetDateTime.class, uid)).isNull();
    }

    @Test
    void lockedUntilIsNotExtendedByRetriesDuringALock() throws Exception {
        String phone = TestData.phone();
        long uid = TestData.register(mvc, TestData.registerBody(phone)).get("user").get("id").asLong();
        for (int i = 0; i < 5; i++) {
            TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", "wrong-password-" + i)).andExpect(status().isUnauthorized());
        }
        var lockedAt = jdbc.queryForObject("SELECT locked_until FROM users WHERE id = ?", java.time.OffsetDateTime.class, uid);
        assertThat(lockedAt).isNotNull();

        for (int i = 0; i < 8; i++) { // wrong and correct passwords while locked
            TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", i % 2 == 0 ? "wrong-again-" + i : TestData.PASSWORD))
                    .andExpect(status().isUnauthorized());
        }
        var after = jdbc.queryForObject("SELECT locked_until FROM users WHERE id = ?", java.time.OffsetDateTime.class, uid);
        assertThat(after.toInstant()).isEqualTo(lockedAt.toInstant());                      // not extended
        assertThat(jdbc.queryForObject("SELECT failed_logins FROM users WHERE id = ?", Integer.class, uid)).isZero(); // counter not advanced
        assertThat(audits("AUTH_LOCKOUT", uid)).isEqualTo(1);                                // no second lockout event
    }

    @Test
    void auditRowsAreWrittenForRegisterLoginFailedSuccessLockout() throws Exception {
        String phone = TestData.phone();
        long uid = TestData.register(mvc, TestData.registerBody(phone)).get("user").get("id").asLong();
        assertThat(audits("AUTH_REGISTER", uid)).isEqualTo(1);

        TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", TestData.PASSWORD)).andExpect(status().isOk());
        assertThat(audits("AUTH_LOGIN_SUCCESS", uid)).isEqualTo(1);

        TestData.post(mvc, "/api/auth/login", Map.of("identifier", phone, "password", "wrong-password-x")).andExpect(status().isUnauthorized());
        assertThat(audits("AUTH_LOGIN_FAILED", uid)).isEqualTo(1);

        // audit rows never contain secrets or the raw identifier
        var rows = jdbc.queryForList("SELECT metadata_json, ip_address FROM audit_logs WHERE user_id = ?", uid);
        assertThat(rows).isNotEmpty();
        for (var row : rows) {
            String meta = String.valueOf(row.get("metadata_json"));
            assertThat(meta).doesNotContain(TestData.PASSWORD).doesNotContain("wrong-password").doesNotContain(phone);
        }
        // failed login for an unknown identifier is logged without user id and without the identifier itself
        String ghost = TestData.phone();
        TestData.post(mvc, "/api/auth/login", Map.of("identifier", ghost, "password", "wrong-password-y")).andExpect(status().isUnauthorized());
        Integer ghostRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE event_type = 'AUTH_LOGIN_FAILED' AND user_id IS NULL AND metadata_json LIKE '%unknown%' AND metadata_json NOT LIKE ?",
                Integer.class, "%" + ghost + "%");
        assertThat(ghostRows).isGreaterThan(0);
    }

    @Test
    void malformedLoginBodyIsCleanFourHundred() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/auth/login")
                        .contentType("application/json").content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.path").value("/api/auth/login"));
    }

    @Test
    void auditLogsIsAppendOnlyInApplicationCode() throws Exception {
        try (var files = java.nio.file.Files.walk(java.nio.file.Path.of("src/main"))) {
            for (var f : (Iterable<java.nio.file.Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                String src = java.nio.file.Files.readString(f).toLowerCase();
                assertThat(src).as(f.toString()).doesNotContain("update audit_logs").doesNotContain("delete from audit_logs");
            }
        }
    }
}
