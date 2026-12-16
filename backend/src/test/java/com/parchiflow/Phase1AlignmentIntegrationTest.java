package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Spec field names, parchi numbers, shop settings, and a substituted weigh-in. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1AlignmentIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void loginAcceptsMobileAndRegisterAcceptsSpecNames() throws Exception {
        String phone = TestData.phone();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of(
                                "ownerName", "Ramesh Sharma",
                                "mobile", phone,
                                "password", TestData.PASSWORD,
                                "shopName", "Sharma Kirana " + phone,
                                "whatsappNumber", "9876543210"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.shop.shopSlug").isNotEmpty())
                .andExpect(jsonPath("$.expiresInSeconds").value(900));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of("mobile", phone, "password", TestData.PASSWORD))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    void ratePatchParchiRefShopSettingsAndSubstitutedWeighIn() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String auth = TestData.bearer(reg);
        long rice = TestData.item(mvc, reg, "Align Rice", "KG", "40.00").get("id").asLong();
        long dal = TestData.item(mvc, reg, "Align Dal", "KG", "80.00").get("id").asLong();

        mvc.perform(patch("/api/rate-card/" + rice).header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of("ratePerBaseUnit", "42.00", "reason", "Wholesale price change"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ratePerBaseUnit").value(42.00))
                .andExpect(jsonPath("$.canonicalName").value("Align Rice"));

        String slug = reg.get("shop").get("shopSlug").asText();
        String created = mvc.perform(post("/api/public/shops/" + slug + "/parchis").contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(TestData.parchi(TestData.line(rice, "WEIGHT", "1", "KG", "one")))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parchiRef").exists())
                .andReturn().getResponse().getContentAsString();
        JsonNode body = TestData.JSON.readTree(created);
        assertThat(body.get("parchiRef").asText()).matches("PF-\\d{8}-\\d{3}");
        long id = body.get("parchiId").asLong();

        String detail = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/parchis/" + id)
                        .header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parchiRef").value(body.get("parchiRef").asText()))
                .andExpect(jsonPath("$.paymentStatus").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        long lineId = TestData.JSON.readTree(detail).get("lines").get(0).get("id").asLong();

        mvc.perform(put("/api/parchis/" + id + "/reconcile").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of(
                                "version", 0,
                                "lines", java.util.List.of(Map.of(
                                        "lineId", lineId,
                                        "lineStatus", "SUBSTITUTED",
                                        "actualQty", "1.000",
                                        "substitutedItemId", dal,
                                        "substitutionNote", "Rice finished, dal instead"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.lines[0].lineStatus").value("SUBSTITUTED"));

        mvc.perform(put("/api/shop/me").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of(
                                "shopName", reg.get("shop").get("shopName").asText(),
                                "shopSlug", slug,
                                "defaultLanguage", "as",
                                "roundOffMode", "FLOOR_RUPEE",
                                "varianceThresholdPct", "6.50"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roundOffMode").value("FLOOR_RUPEE"))
                .andExpect(jsonPath("$.varianceThresholdPct").value(6.50))
                .andExpect(jsonPath("$.defaultLanguage").value("as"));

        String nullable = jdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns WHERE table_name = 'parchi_orders' AND column_name = 'payment_status'",
                String.class);
        assertThat(nullable).isEqualTo("NO");
        assertThat(jdbc.queryForObject("SELECT payment_status FROM parchi_orders WHERE id = ?", String.class, id)).isEqualTo("UNPAID");
    }

    @Test
    void parallelSubmitsToOneShopGetDistinctRefs() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long rice = TestData.item(mvc, reg, "Race Rice", "KG", "40.00").get("id").asLong();
        String slug = reg.get("shop").get("shopSlug").asText();
        String body = TestData.JSON.writeValueAsString(TestData.parchi(TestData.line(rice, "WEIGHT", "1", "KG", "one")));
        int n = 8;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        try {
            List<Future<String>> futures = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                futures.add(pool.submit(() -> {
                    var result = mvc.perform(post("/api/public/shops/" + slug + "/parchis")
                                    .contentType(MediaType.APPLICATION_JSON).content(body))
                            .andReturn().getResponse();
                    assertThat(result.getStatus()).isEqualTo(201);
                    return TestData.JSON.readTree(result.getContentAsString()).get("parchiRef").asText();
                }));
            }
            Set<String> refs = new HashSet<>();
            for (Future<String> future : futures) refs.add(future.get(30, TimeUnit.SECONDS));
            assertThat(refs).hasSize(n);
        } finally {
            pool.shutdownNow();
        }
    }
}
