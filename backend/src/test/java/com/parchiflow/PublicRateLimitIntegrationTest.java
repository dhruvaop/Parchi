package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.parchiflow.security.RateLimiter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/** Real defaults: 20 / min / IP and 60 / min / shop on POST /api/public/shops/{slug}/parchis. */
@SpringBootTest(properties = {"app.rate-limit.public-parchi-per-ip=20", "app.rate-limit.public-parchi-per-shop=60"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PublicRateLimitIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired RateLimiter limiter;

    @BeforeEach
    void reset() {
        limiter.reset();
    }

    private int submit(String slug, String ip, String xff) throws Exception {
        var req = MockMvcRequestBuilders.post("/api/public/shops/" + slug + "/parchis")
                .with(r -> { r.setRemoteAddr(ip); return r; })
                .contentType("application/json")
                .content("{\"customerName\":\"A\",\"lines\":[{\"requestedType\":\"COUNT\",\"requestedQty\":1,\"requestedUnit\":\"PCS\",\"rawLineText\":\"x\"}]}");
        if (xff != null) req.header("X-Forwarded-For", xff);
        return mvc.perform(req).andReturn().getResponse().getStatus();
    }

    @Test
    void twentyFirstSubmitFromOneIpIs429WithRetryAfterAndXffIsIgnored() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String slug = reg.get("shop").get("shopSlug").asText();
        for (int i = 0; i < 20; i++) {
            assertThat(submit(slug, "198.51.100.1", null)).isEqualTo(201);
        }
        mvc.perform(MockMvcRequestBuilders.post("/api/public/shops/" + slug + "/parchis")
                        .with(r -> { r.setRemoteAddr("198.51.100.1"); return r; })
                        .header("X-Forwarded-For", "203.0.113.99")   // spoofing attempt
                        .contentType("application/json").content("{}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.error").value("Too Many Requests"));
        // another IP is unaffected
        assertThat(submit(slug, "198.51.100.2", null)).isEqualTo(201);
    }

    @Test
    void perShopLimitOf60AppliesAcrossDifferentIps() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        JsonNode other = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String slug = reg.get("shop").get("shopSlug").asText();
        int sent = 0;
        for (int ipIdx = 0; ipIdx < 3; ipIdx++) {
            for (int i = 0; i < 20; i++, sent++) {
                assertThat(submit(slug, "192.0.2." + (10 + ipIdx), null)).as("request %d", sent).isEqualTo(201);
            }
        }
        assertThat(sent).isEqualTo(60);
        assertThat(submit(slug, "192.0.2.50", null)).isEqualTo(429);       // fresh IP, but the shop bucket is full
        assertThat(submit(other.get("shop").get("shopSlug").asText(), "192.0.2.50", null)).isEqualTo(201); // other shop unaffected
    }

    @Test
    void readEndpointsAreNotLimitedByTheSubmitBucket() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String slug = reg.get("shop").get("shopSlug").asText();
        for (int i = 0; i < 25; i++) {
            mvc.perform(get("/api/public/shops/" + slug).with(r -> { r.setRemoteAddr("198.51.100.77"); return r; })).andExpect(status().isOk());
        }
    }
}
