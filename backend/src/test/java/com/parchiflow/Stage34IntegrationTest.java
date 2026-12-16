package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Stage34IntegrationTest {

    static final com.fasterxml.jackson.databind.ObjectMapper EXACT = new com.fasterxml.jackson.databind.ObjectMapper()
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .setNodeFactory(com.fasterxml.jackson.databind.node.JsonNodeFactory.withExactBigDecimals(true));

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private JsonNode shop() throws Exception {
        return TestData.register(mvc, TestData.registerBody(TestData.phone()));
    }

    private static String slug(JsonNode reg) {
        return reg.get("shop").get("shopSlug").asText();
    }

    private JsonNode body(ResultActions r) throws Exception {
        return EXACT.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, JsonNode reg, Object json) throws Exception {
        if (reg != null) b.header("Authorization", TestData.bearer(reg));
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsString(json));
        return mvc.perform(b);
    }

    private static BigDecimal dec(JsonNode n) {
        return new BigDecimal(n.asText());
    }

    // ------------------------------------------------------------------ Stage 3 parse

    @Test
    void publicParseMultilingualAgainstShopRateCard() throws Exception {
        JsonNode a = shop();
        TestData.item(mvc, a, "Sugar", "KG", "45.50");
        TestData.item(mvc, a, "Atta", "KG", "40.00");
        TestData.item(mvc, a, "Mustard Oil", "L", "180.00");
        TestData.item(mvc, a, "Toor Dal", "KG", "160.00");
        String text = "आधा किलो चीनी\n৫০০ গ্রাম চিনি\n₹50 ka sarson tel\nஅரை கிலோ சர்க்கரை\nsawa kilo arhar dal\n2 kg dragon fruit\nNamaste bhaiya";
        JsonNode r = body(send(post("/api/public/shops/" + slug(a) + "/parchis/parse"), null, Map.of("rawText", text)).andExpect(status().isOk()));
        JsonNode l = r.get("parsedLines");
        assertThat(l).hasSize(6);
        assertThat(l.get(0).get("canonicalName").asText()).isEqualTo("Sugar");
        assertThat(dec(l.get(0).get("requestedQty"))).isEqualByComparingTo("0.5");
        assertThat(l.get(0).get("estimatedLineTotal").asText()).isEqualTo("22.75");
        assertThat(l.get(1).get("requestedUnit").asText()).isEqualTo("G");
        assertThat(l.get(1).get("estimatedLineTotal").asText()).isEqualTo("22.75");
        assertThat(l.get(2).get("requestedType").asText()).isEqualTo("AMOUNT_INR");
        assertThat(l.get(2).get("canonicalName").asText()).isEqualTo("Mustard Oil");
        assertThat(l.get(2).get("estimatedLineTotal").asText()).isEqualTo("50.00");
        assertThat(l.get(3).get("canonicalName").asText()).isEqualTo("Sugar");
        assertThat(l.get(4).get("canonicalName").asText()).isEqualTo("Toor Dal");
        assertThat(l.get(4).get("estimatedLineTotal").asText()).isEqualTo("200.00");
        assertThat(l.get(5).get("matched").asBoolean()).isFalse();
        assertThat(l.get(5).get("lineStatus").asText()).isEqualTo("MISSING_RATE");
        assertThat(r.get("unmatchedCount").asInt()).isEqualTo(1);
        assertThat(r.get("estimatedSubtotal").asText()).isEqualTo("318.25");
        assertThat(r.get("ignoredLines").get(0).asText()).isEqualTo("Namaste bhaiya");
    }

    @Test
    void parseValidationAndShopkeeperParse() throws Exception {
        JsonNode a = shop();
        send(post("/api/public/shops/" + slug(a) + "/parchis/parse"), null, Map.of("rawText", "")).andExpect(status().isBadRequest());
        send(post("/api/public/shops/" + slug(a) + "/parchis/parse"), null, Map.of("rawText", "x".repeat(2001))).andExpect(status().isBadRequest());
        send(post("/api/public/shops/" + slug(a) + "/parchis/parse"), null, Map.of("rawText", "1 kg atta", "evil", true)).andExpect(status().isBadRequest());
        send(post("/api/public/shops/no-such-shop-xyz/parchis/parse"), null, Map.of("rawText", "1 kg atta")).andExpect(status().isNotFound());
        send(post("/api/parchis/parse"), null, Map.of("rawText", "1 kg atta")).andExpect(status().isUnauthorized());
        TestData.item(mvc, a, "Atta", "KG", "40.00");
        JsonNode r = body(send(post("/api/parchis/parse"), a, Map.of("rawText", "२ किलो आटा")).andExpect(status().isOk()));
        assertThat(r.get("parsedLines").get(0).get("estimatedLineTotal").asText()).isEqualTo("80.00");
    }

    @Test
    void parserIsInertAgainstXssAndSqli() throws Exception {
        JsonNode a = shop();
        TestData.item(mvc, a, "Salt", "KG", "20.00");
        String evil = "<script>alert(1)</script> 1 kg namak\n'; DROP TABLE parchi_orders; --\n\" OR 1=1 -- 2 kg\n${jndi:ldap://x}";
        JsonNode r = body(send(post("/api/public/shops/" + slug(a) + "/parchis/parse"), null, Map.of("rawText", evil)).andExpect(status().isOk()));
        assertThat(r.get("parsedLines").get(0).get("canonicalName").asText()).isEqualTo("Salt");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM parchi_orders", Integer.class)).isNotNull(); // table still there
        for (JsonNode l : r.get("parsedLines")) assertThat(l.get("canonicalName").isNull() || l.get("canonicalName").asText().equals("Salt")).isTrue();
    }

    // ------------------------------------------------------------------ Stage 4 queue + reconcile

    private JsonNode submit(JsonNode reg, Map<String, Object> parchi) throws Exception {
        return body(send(post("/api/public/shops/" + slug(reg) + "/parchis"), null, parchi).andExpect(status().isCreated()));
    }

    @SuppressWarnings("unchecked")
    @Test
    void weighInReconcileFinalizeShareAndLocking() throws Exception {
        JsonNode a = shop();
        long dal = TestData.item(mvc, a, "Toor Dal", "KG", "160.00").get("id").asLong();
        long sugar = TestData.item(mvc, a, "Sugar", "KG", "45.50").get("id").asLong();
        Map<String, Object> p = TestData.parchi(TestData.line(dal, "WEIGHT", "0.5", "KG", "आधा किलो अरहर दाल"),
                TestData.line(sugar, "WEIGHT", "250", "G", "250 g sugar"),
                TestData.line(null, "AMOUNT_INR", "50", "INR", "₹50 ka dhaniya"));
        p.put("customerPhone", "9876543210");
        p.put("customerName", "Asha + Ravi");
        long id = submit(a, p).get("parchiId").asLong();

        JsonNode list = body(send(get("/api/parchis"), a, null).andExpect(status().isOk()));
        assertThat(list.get(0).get("id").asLong()).isEqualTo(id);
        JsonNode d = body(send(get("/api/parchis/" + id), a, null).andExpect(status().isOk()));
        assertThat(d.get("version").asLong()).isZero();
        long l1 = d.get("lines").get(0).get("id").asLong(), l2 = d.get("lines").get(1).get("id").asLong(), l3 = d.get("lines").get(2).get("id").asLong();

        // Rate card change after submission must NOT re-price (snapshot immutability).
        Map<String, Object> upd = new LinkedHashMap<>(Map.of("canonicalName", "Toor Dal", "aliases", List.of(), "baseUnit", "KG", "ratePerBaseUnit", 999));
        send(put("/api/rate-card/" + dal), a, upd).andExpect(status().isOk());

        Map<String, Object> save = new LinkedHashMap<>();
        save.put("version", 0);
        save.put("lines", List.of(Map.of("lineId", l1, "actualQty", 0.540, "actualUnit", "KG", "lineStatus", "FULFILLED"),
                Map.of("lineId", l2, "actualQty", 0.333, "actualUnit", "KG", "lineStatus", "PARTIAL")));
        JsonNode s1 = body(send(put("/api/parchis/" + id + "/reconcile"), a, save).andExpect(status().isOk()));
        assertThat(s1.get("status").asText()).isEqualTo("WEIGHING");
        assertThat(s1.get("version").asLong()).isEqualTo(1);
        assertThat(s1.get("lines").get(0).get("actualLineTotal").asText()).isEqualTo("86.40");   // 0.540 x 160.00
        assertThat(s1.get("lines").get(0).get("unitRateSnapshot").asText()).isEqualTo("160.00");
        assertThat(s1.get("lines").get(1).get("actualLineTotal").asText()).isEqualTo("15.15");   // 0.333 x 45.50 = 15.1515
        assertThat(s1.get("lines").get(0).get("actualQty").asText()).isEqualTo("0.540");

        // stale version -> 409
        send(put("/api/parchis/" + id + "/reconcile"), a, save).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Parchi was modified concurrently; reload and retry"));

        // missing rate line without override -> 422 on finalize? budget line is billed at its rupees, so finalize succeeds.
        Map<String, Object> fin = new LinkedHashMap<>();
        fin.put("version", 1);
        fin.put("finalize", true);
        JsonNode f = body(send(put("/api/parchis/" + id + "/reconcile"), a, fin).andExpect(status().isOk()));
        assertThat(f.get("status").asText()).isEqualTo("FINALIZED");
        assertThat(f.get("lines").get(2).get("actualLineTotal").asText()).isEqualTo("50.00");
        assertThat(f.get("actualSubtotal").asText()).isEqualTo("151.55");                       // 86.40 + 15.15 + 50.00
        assertThat(f.get("roundOff").asText()).isEqualTo("0.45");                               // NEAREST_RUPEE
        assertThat(f.get("finalPayable").asText()).isEqualTo("152.00");
        assertThat(f.has("whatsappShareUrl")).isFalse();
        assertThat(f.has("paymentStatus")).isFalse();
        assertThat(f.has("shareText")).isFalse();

        // edits after finalization -> 409
        Map<String, Object> late = new LinkedHashMap<>(Map.of("version", f.get("version").asLong(), "lines",
                List.of(Map.of("lineId", l1, "actualQty", 1, "lineStatus", "FULFILLED"))));
        send(put("/api/parchis/" + id + "/reconcile"), a, late).andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE event_type = 'PARCHI_FINALIZED' AND shop_id = ?", Integer.class,
                a.get("shop").get("id").asLong())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE event_type = 'PARCHI_RECONCILED' AND shop_id = ?", Integer.class,
                a.get("shop").get("id").asLong())).isEqualTo(1);
    }

    @Test
    void missingRateNeedsOverrideAndOutOfStockIsZero() throws Exception {
        JsonNode a = shop();
        long salt = TestData.item(mvc, a, "Salt", "KG", "20.00").get("id").asLong();
        long id = submit(a, TestData.parchi(TestData.line(salt, "WEIGHT", "1", "KG", "1 kg salt"),
                TestData.line(null, "COUNT", "2", "PCS", "agarbatti"))).get("parchiId").asLong();
        JsonNode d = body(send(get("/api/parchis/" + id), a, null));
        long l1 = d.get("lines").get(0).get("id").asLong(), l2 = d.get("lines").get(1).get("id").asLong();
        send(put("/api/parchis/" + id + "/reconcile"), a, Map.of("version", 0, "finalize", true)).andExpect(status().isUnprocessableEntity());
        send(put("/api/parchis/" + id + "/reconcile"), a, Map.of("version", 0, "finalize", true, "paymentMode", "CASH")).andExpect(status().isBadRequest());
        JsonNode f = body(send(put("/api/parchis/" + id + "/reconcile"), a, Map.of("version", 0, "finalize", true,
                "lines", List.of(Map.of("lineId", l1, "lineStatus", "OUT_OF_STOCK"),
                        Map.of("lineId", l2, "lineStatus", "FULFILLED", "overrideUnitRate", 12.5)))).andExpect(status().isOk()));
        assertThat(f.get("lines").get(0).get("actualLineTotal").asText()).isEqualTo("0.00");
        assertThat(f.get("lines").get(1).get("actualLineTotal").asText()).isEqualTo("25.00");
        assertThat(f.get("status").asText()).isEqualTo("FINALIZED");
        assertThat(f.has("paymentStatus")).isFalse();
    }

    @Test
    void crossShopIdorIs404OnParchisAndUdhaar() throws Exception {
        JsonNode a = shop(), b = shop();
        long salt = TestData.item(mvc, a, "Salt", "KG", "20.00").get("id").asLong();
        long id = submit(a, TestData.parchi(TestData.line(salt, "WEIGHT", "1", "KG", "salt"))).get("parchiId").asLong();
        send(get("/api/parchis/" + id), b, null).andExpect(status().isNotFound());
        send(put("/api/parchis/" + id + "/reconcile"), b, Map.of("version", 0, "finalize", true)).andExpect(status().isNotFound());
        assertThat(body(send(get("/api/parchis"), b, null))).isEmpty();
        send(get("/api/udhaar"), a, null).andExpect(status().isNotFound());
        send(post("/api/whatsapp/send"), a, Map.of("text", "hi")).andExpect(status().isNotFound());
        send(post("/api/ai/parse"), a, Map.of("rawText", "1 kg atta")).andExpect(status().isNotFound());
        send(patch("/api/parchis/" + id + "/payment-status"), a, Map.of("paymentStatus", "PAID")).andExpect(status().isNotFound());
        send(get("/api/udhaar"), null, null).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT status FROM parchi_orders WHERE id = ?", String.class, id)).isEqualTo("ESTIMATED");
    }

    @Test
    void walkInQuickBillCreatesShopOrigin() throws Exception {
        JsonNode a = shop();
        long salt = TestData.item(mvc, a, "Salt", "KG", "20.00").get("id").asLong();
        JsonNode d = body(send(post("/api/parchis"), a, TestData.parchi(TestData.line(salt, "WEIGHT", "500", "G", "500 g namak")))
                .andExpect(status().isCreated()));
        assertThat(d.get("origin").asText()).isEqualTo("SHOP");
        assertThat(d.get("estimatedSubtotal").asText()).isEqualTo("10.00");
        assertThat(jdbc.queryForObject("SELECT guest_token_hash FROM parchi_orders WHERE id = ?", String.class, d.get("id").asLong())).isNull();
    }
}
