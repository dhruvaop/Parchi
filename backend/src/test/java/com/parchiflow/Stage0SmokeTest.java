package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.parchiflow.config.AppProperties;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.parchiflow.security.JwtService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Stage0SmokeTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwtService;
    @Autowired AppProperties props;

    @Test
    void healthIsPublicAndHasExpectedBody() throws Exception {
        mvc.perform(get("/api/public/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.app").value("ParchiFlow"))
                .andExpect(jsonPath("$.stage").value(4))
                .andExpect(jsonPath("$.commit").doesNotExist());
    }

    @Test
    void securityHeadersPresent() throws Exception {
        mvc.perform(get("/api/public/health"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("default-src 'none'")))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("frame-ancestors 'none'")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void flywayV1AppliedAndCoreTablesExist() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" IN ('1','2','3','4','5') AND \"success\" = TRUE", Integer.class);
        assertThat(applied).isEqualTo(5);
        for (String t : List.of("users", "shops", "rate_card_items", "rate_history", "parchi_orders", "parchi_lines", "udhaar_records", "audit_logs")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class)).as(t).isNotNull();
        }
        // shop_slug must be UNIQUE: two shops (different owners) with the same slug are rejected
        jdbc.update("INSERT INTO users(full_name, phone, password_hash) VALUES ('T1', '9000000001', 'x')");
        jdbc.update("INSERT INTO users(full_name, phone, password_hash) VALUES ('T2', '9000000002', 'x')");
        Long u1 = jdbc.queryForObject("SELECT id FROM users WHERE phone = '9000000001'", Long.class);
        Long u2 = jdbc.queryForObject("SELECT id FROM users WHERE phone = '9000000002'", Long.class);
        jdbc.update("INSERT INTO shops(owner_user_id, shop_slug, shop_name) VALUES (?, 'dup-slug', 'A')", u1);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update("INSERT INTO shops(owner_user_id, shop_slug, shop_name) VALUES (?, 'dup-slug', 'B')", u2));
        // solo MVP: one shop per owner
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update("INSERT INTO shops(owner_user_id, shop_slug, shop_name) VALUES (?, 'other-slug', 'C')", u1));
    }

    @Test
    void protectedApiRequiresBearerAndErrorHasNoStackTrace() throws Exception {
        MvcResult r = mvc.perform(get("/api/shops/1/rate-card"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.error").value("Unauthorized"))
                .andExpect(jsonPath("$.path").value("/api/shops/1/rate-card"))
                .andExpect(jsonPath("$.timestamp").exists())
                .andReturn();
        String body = r.getResponse().getContentAsString();
        assertThat(body).doesNotContain("Exception").doesNotContain("at org.").doesNotContain("trace");
    }

    @Test
    void unknownAuthenticatedRouteReturnsCleanJson404AndPublicWildcardsAreClosed() throws Exception {
        // Stage 1: /api/public/** and /api/auth/** are no longer wildcards -> unknown paths need a token (401)
        mvc.perform(get("/api/public/nope")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/nope")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/login")).andExpect(status().isUnauthorized());     // wrong method on exact endpoint
        mvc.perform(post("/api/public/health")).andExpect(status().isUnauthorized()); // only GET is public
        MvcResult r = mvc.perform(get("/api/nothing-here").header("Authorization", "Bearer " + validToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Resource not found"))
                .andReturn();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("Exception").doesNotContain("at org.");
    }

    @Test
    void malformedJsonReturnsClean400() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.path").value("/api/auth/login"));
    }

    @Test
    void validBearerJwtIsAcceptedPastSecurity() throws Exception {
        // Real user (JWT sub is resolved in the DB) -> 404 for a non-existent route proves authentication passed.
        mvc.perform(get("/api/shops/1/rate-card").header(HttpHeaders.AUTHORIZATION, "Bearer " + validToken()))
                .andExpect(status().isNotFound());
        // A well-signed token for a user that does not exist is not authenticated.
        mvc.perform(get("/api/shops/1/rate-card").header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtService.issue(987654321L, "SHOPKEEPER")))
                .andExpect(status().isUnauthorized());
    }

    private String validToken() throws Exception {
        return TestData.register(mvc, TestData.registerBody(TestData.phone())).get("accessToken").asText();
    }

    @Test
    void algNoneAndWrongKeyAndExpiredJwtsAreRejected() throws Exception {
        String header = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"1\",\"role\":\"SHOPKEEPER\"}".getBytes(StandardCharsets.UTF_8));
        String none = header + "." + payload + ".";

        SecretKey otherKey = Keys.hmacShaKeyFor("another-throwaway-key-0123456789-abcdefghijkl".getBytes(StandardCharsets.UTF_8));
        String wrongKey = Jwts.builder().subject("1").claim("role", "SHOPKEEPER")
                .expiration(new Date(System.currentTimeMillis() + 60_000)).signWith(otherKey).compact();

        SecretKey ourKey = Keys.hmacShaKeyFor(props.jwt().secret().getBytes(StandardCharsets.UTF_8));
        String expired = Jwts.builder().subject("1").claim("role", "SHOPKEEPER")
                .expiration(new Date(System.currentTimeMillis() - 60_000)).signWith(ourKey).compact();

        for (String bad : List.of(none, wrongKey, expired, "garbage")) {
            mvc.perform(get("/api/shops/1/rate-card").header(HttpHeaders.AUTHORIZATION, "Bearer " + bad))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Test
    void corsAllowsConfiguredOriginOnly() throws Exception {
        mvc.perform(options("/api/public/health")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));

        mvc.perform(options("/api/auth/refresh")
                        .header("Origin", "http://localhost:5173")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,x-xsrf-token"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.containsString("x-xsrf-token")))
                .andExpect(header().string("Access-Control-Expose-Headers", org.hamcrest.Matchers.containsString("X-XSRF-TOKEN")));

        mvc.perform(options("/api/public/health")
                        .header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));

        mvc.perform(get("/api/public/health").header("Origin", "https://evil.example"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void noSessionCookieIsIssued() throws Exception {
        mvc.perform(get("/api/public/health"))
                .andExpect(header().doesNotExist("Set-Cookie"));
    }

    @Test
    void nonApiPathsAreDenied() throws Exception {
        mvc.perform(get("/h2-console")).andExpect(status().is4xxClientError());
        mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().is4xxClientError()); // swagger disabled by default
    }

    @Test
    void aiConfigIsAbsent() {
        assertThat(props.toString()).doesNotContain("ai");
    }
}
