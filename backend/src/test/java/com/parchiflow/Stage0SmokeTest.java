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
                .andExpect(jsonPath("$.stage").value(0));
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
                "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" = '1' AND \"success\" = TRUE", Integer.class);
        assertThat(applied).isEqualTo(1);
        for (String t : List.of("users", "shops", "rate_card_items", "rate_history", "parchi_orders", "parchi_lines", "udhaar_records")) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM " + t, Integer.class);
            assertThat(n).as(t).isZero();
        }
        // shop_slug must be UNIQUE: two shops with the same slug are rejected
        jdbc.update("INSERT INTO users(full_name, phone, password_hash) VALUES ('T', '9000000001', 'x')");
        Long uid = jdbc.queryForObject("SELECT id FROM users WHERE phone = '9000000001'", Long.class);
        jdbc.update("INSERT INTO shops(owner_user_id, shop_slug, shop_name) VALUES (?, 'dup-slug', 'A')", uid);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DuplicateKeyException.class,
                () -> jdbc.update("INSERT INTO shops(owner_user_id, shop_slug, shop_name) VALUES (?, 'dup-slug', 'B')", uid));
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
    void unknownPublicRouteReturnsCleanJson404() throws Exception {
        MvcResult r = mvc.perform(get("/api/public/nope"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Resource not found"))
                .andReturn();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("Exception").doesNotContain("at org.");
    }

    @Test
    void malformedJsonReturnsClean400() throws Exception {
        mvc.perform(post("/api/auth/anything").contentType(MediaType.APPLICATION_JSON).content("{bad"))
                .andExpect(status().is4xxClientError()) // route not implemented yet; must still be a clean JSON 4xx, never 500
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.path").value("/api/auth/anything"));
    }

    @Test
    void validBearerJwtIsAcceptedPastSecurity() throws Exception {
        String token = jwtService.issue(42L, "SHOPKEEPER");
        // No controller yet -> 404 (not 401/403) proves authentication passed.
        mvc.perform(get("/api/shops/1/rate-card").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isNotFound());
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
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));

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
    void aiIsDisabledByDefault() {
        assertThat(props.ai().enabled()).isFalse();
    }
}
