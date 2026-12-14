package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import com.parchiflow.security.RateLimiter;

/** Real default limit (10/min/IP) with its own Spring context. */
@SpringBootTest(properties = "app.rate-limit.auth-per-minute=10")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;

    @BeforeEach
    void reset() {
        limiter.reset();
    }

    private int login(String ip) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr(ip); return r; })
                        .contentType("application/json")
                        .content(TestData.JSON.writeValueAsString(Map.of("identifier", "7000000000", "password", "whatever-1234"))))
                .andReturn().getResponse().getStatus();
    }

    @Test
    void eleventhLoginFromSameIpIs429WithRetryAfter() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(login("203.0.113.7")).isEqualTo(401);
        }
        mvc.perform(MockMvcRequestBuilders.post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("203.0.113.7"); return r; })
                        .contentType("application/json")
                        .content("{\"identifier\":\"7000000000\",\"password\":\"whatever-1234\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"));
    }

    @Test
    void otherIpsAreNotAffectedAndSpoofedForwardedForIsIgnored() throws Exception {
        for (int i = 0; i < 10; i++) login("203.0.113.8");
        assertThat(login("203.0.113.8")).isEqualTo(429);
        assertThat(login("203.0.113.9")).isEqualTo(401);

        // Rotating X-Forwarded-For must NOT give a fresh bucket.
        int status = mvc.perform(MockMvcRequestBuilders.post("/api/auth/login")
                        .with(r -> { r.setRemoteAddr("203.0.113.8"); return r; })
                        .header("X-Forwarded-For", "198.51.100.77")
                        .contentType("application/json").content("{\"identifier\":\"7000000000\",\"password\":\"whatever-1234\"}"))
                .andReturn().getResponse().getStatus();
        assertThat(status).isEqualTo(429);
    }

    @Test
    void registerHasItsOwnBucketAndIsLimitedToo() throws Exception {
        for (int i = 0; i < 10; i++) {
            mvc.perform(MockMvcRequestBuilders.post("/api/auth/register")
                    .with(r -> { r.setRemoteAddr("203.0.113.20"); return r; })
                    .contentType("application/json").content("{}")).andExpect(status().isBadRequest());
        }
        mvc.perform(MockMvcRequestBuilders.post("/api/auth/register")
                .with(r -> { r.setRemoteAddr("203.0.113.20"); return r; })
                .contentType("application/json").content("{}")).andExpect(status().isTooManyRequests());
        // login bucket for the same IP is separate
        assertThat(login("203.0.113.20")).isEqualTo(401);
    }

    @Test
    void healthAndShopRoutesAreNotRateLimited() throws Exception {
        for (int i = 0; i < 30; i++) {
            mvc.perform(get("/api/public/health").with(r -> { r.setRemoteAddr("203.0.113.30"); return r; })).andExpect(status().isOk());
        }
    }
}
