package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateCardIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private JsonNode shopkeeper() throws Exception {
        return TestData.register(mvc, TestData.registerBody(TestData.phone()));
    }

    private Map<String, Object> body(String name, String unit, String rate) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("canonicalName", name);
        m.put("aliases", List.of("arhar", "अरहर"));
        m.put("baseUnit", unit);
        m.put("ratePerBaseUnit", new BigDecimal(rate));
        m.put("isLoose", true);
        m.put("inStock", true);
        return m;
    }

    private ResultActions send(String method, String url, JsonNode reg, Object b) throws Exception {
        var req = switch (method) {
            case "POST" -> post(url);
            case "PUT" -> put(url);
            default -> throw new IllegalArgumentException();
        };
        req.contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsString(b));
        if (reg != null) req.header("Authorization", TestData.bearer(reg));
        return mvc.perform(req);
    }

    private int audits(String event, long shopId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE event_type = ? AND shop_id = ?", Integer.class, event, shopId);
    }

    @Test
    void unauthenticatedIs401() throws Exception {
        mvc.perform(get("/api/rate-card")).andExpect(status().isUnauthorized());
        send("POST", "/api/rate-card", null, body("X Item", "KG", "10.00")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/rate-card/1")).andExpect(status().isUnauthorized());
    }

    @Test
    void createReadUpdateSoftDeleteHappyPathWithHistoryAndAudit() throws Exception {
        JsonNode reg = shopkeeper();
        long shopId = reg.get("shop").get("id").asLong();

        String created = send("POST", "/api/rate-card", reg, body("Toor Dal", "KG", "160")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.canonicalName").value("Toor Dal"))
                .andExpect(jsonPath("$.baseUnit").value("KG"))
                .andExpect(jsonPath("$.ratePerBaseUnit").value(160.00))
                .andExpect(jsonPath("$.isLoose").value(true))
                .andExpect(jsonPath("$.inStock").value(true))
                .andExpect(jsonPath("$.active").value(true))
                .andExpect(jsonPath("$.aliases[1]").value("अरहर"))
                .andReturn().getResponse().getContentAsString();
        long id = TestData.JSON.readTree(created).get("id").asLong();
        assertThat(created).contains("\"ratePerBaseUnit\":160.00");

        // history row #1: old NULL -> new 160.00
        var h = jdbc.queryForList("SELECT old_rate, new_rate, changed_by FROM rate_history WHERE rate_card_item_id = ?", id);
        assertThat(h).hasSize(1);
        assertThat(h.get(0).get("old_rate")).isNull();
        assertThat((BigDecimal) h.get(0).get("new_rate")).isEqualByComparingTo("160.00");
        assertThat(((Number) h.get(0).get("changed_by")).longValue()).isEqualTo(reg.get("user").get("id").asLong());

        // rate change appends #2
        var upd = body("Toor Dal", "KG", "165.50"); upd.put("reason", "Mandi rate up");
        send("PUT", "/api/rate-card/" + id, reg, upd).andExpect(status().isOk()).andExpect(jsonPath("$.ratePerBaseUnit").value(165.50));
        // non-rate change must NOT add history
        var upd2 = body("Toor Dal", "KG", "165.50"); upd2.put("inStock", false);
        send("PUT", "/api/rate-card/" + id, reg, upd2).andExpect(status().isOk()).andExpect(jsonPath("$.inStock").value(false));
        var hist = jdbc.queryForList("SELECT old_rate, new_rate, reason FROM rate_history WHERE rate_card_item_id = ? ORDER BY id", id);
        assertThat(hist).hasSize(2);
        assertThat((BigDecimal) hist.get(1).get("old_rate")).isEqualByComparingTo("160.00");
        assertThat((BigDecimal) hist.get(1).get("new_rate")).isEqualByComparingTo("165.50");
        assertThat(hist.get(1).get("reason")).isEqualTo("Mandi rate up");

        // list (default active only), then soft delete
        mvc.perform(get("/api/rate-card").header("Authorization", TestData.bearer(reg)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(delete("/api/rate-card/" + id).header("Authorization", TestData.bearer(reg))).andExpect(status().isNoContent());
        mvc.perform(get("/api/rate-card").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/rate-card?active=false").header("Authorization", TestData.bearer(reg)))
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].active").value(false));
        mvc.perform(get("/api/rate-card?active=all").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(1));
        // row still exists (soft delete) and history is intact
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rate_card_items WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rate_history WHERE rate_card_item_id = ?", Integer.class, id)).isEqualTo(2);

        // reactivate via PUT
        var re = body("Toor Dal", "KG", "165.50"); re.put("active", true);
        send("PUT", "/api/rate-card/" + id, reg, re).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));

        assertThat(audits("RATE_ITEM_CREATED", shopId)).isEqualTo(1);
        assertThat(audits("RATE_ITEM_UPDATED", shopId)).isEqualTo(3);
        assertThat(audits("RATE_ITEM_DELETED", shopId)).isEqualTo(1);
        for (String meta : jdbc.queryForList("SELECT metadata_json FROM audit_logs WHERE shop_id = ? AND event_type LIKE 'RATE_ITEM_%'", String.class, shopId)) {
            assertThat(meta).doesNotContain("Toor").doesNotContain("Bearer");
        }
    }

    @Test
    void crossShopReadEditDeleteAre404AndNothingChanges() throws Exception {
        JsonNode a = shopkeeper();
        JsonNode b = shopkeeper();
        long aItem = TestData.item(mvc, a, "A Secret Item", "KG", "50.00").get("id").asLong();

        send("PUT", "/api/rate-card/" + aItem, b, body("Hijacked", "KG", "1.00")).andExpect(status().isNotFound());
        mvc.perform(delete("/api/rate-card/" + aItem).header("Authorization", TestData.bearer(b))).andExpect(status().isNotFound());
        // B's listing never contains A's item
        mvc.perform(get("/api/rate-card?active=all").header("Authorization", TestData.bearer(b)))
                .andExpect(jsonPath("$.length()").value(0));
        // identical 404 body to a non-existent id (no existence oracle)
        String foreign = mvc.perform(delete("/api/rate-card/" + aItem).header("Authorization", TestData.bearer(b))).andReturn().getResponse().getContentAsString();
        String missing = mvc.perform(delete("/api/rate-card/999999").header("Authorization", TestData.bearer(b))).andReturn().getResponse().getContentAsString();
        assertThat(foreign.replaceAll("\"timestamp\":\"[^\"]*\",?", "").replaceAll("/api/rate-card/\\d+", "X"))
                .isEqualTo(missing.replaceAll("\"timestamp\":\"[^\"]*\",?", "").replaceAll("/api/rate-card/\\d+", "X"));

        // A's data untouched
        var row = jdbc.queryForMap("SELECT canonical_name, rate_per_base_unit, active FROM rate_card_items WHERE id = ?", aItem);
        assertThat(row.get("canonical_name")).isEqualTo("A Secret Item");
        assertThat((BigDecimal) row.get("rate_per_base_unit")).isEqualByComparingTo("50.00");
        assertThat(row.get("active")).isEqualTo(true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM rate_history WHERE rate_card_item_id = ?", Integer.class, aItem)).isEqualTo(1);

        // same name in two shops is fine (uniqueness is per shop)
        TestData.item(mvc, b, "A Secret Item", "KG", "70.00");
    }

    @Test
    void validation() throws Exception {
        JsonNode reg = shopkeeper();
        for (String unit : new String[] {"KG", "G", "L", "ML", "PCS", "PKT"}) {
            send("POST", "/api/rate-card", reg, body("Item " + unit, unit, "10.50")).andExpect(status().isCreated());
        }
        send("POST", "/api/rate-card", reg, body("Bad unit", "LB", "10")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("Zero", "KG", "0")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("Negative", "KG", "-5")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("Three decimals", "KG", "10.555")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("Huge", "KG", "100000")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("   ", "KG", "10")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("x".repeat(81), "KG", "10")).andExpect(status().isBadRequest());
        send("POST", "/api/rate-card", reg, body("Line\nbreak", "KG", "10")).andExpect(status().isBadRequest());

        var manyAliases = body("Aliases", "KG", "10"); manyAliases.put("aliases", java.util.Collections.nCopies(21, "a"));
        send("POST", "/api/rate-card", reg, manyAliases).andExpect(status().isBadRequest());
        var longAliases = body("Aliases2", "KG", "10");
        longAliases.put("aliases", java.util.stream.IntStream.range(0, 20).mapToObj(i -> "z".repeat(39) + i).toList());
        send("POST", "/api/rate-card", reg, longAliases).andExpect(status().isBadRequest());

        // mass-assignment / tenant fields are rejected, not ignored
        for (String field : new String[] {"id", "shopId", "shop_id", "updatedAt", "ownerUserId"}) {
            var b = body("Mass " + field, "KG", "10"); b.put(field, 1);
            send("POST", "/api/rate-card", reg, b).andExpect(status().isBadRequest());
        }
        // duplicate name (case-insensitive) -> 409
        send("POST", "/api/rate-card", reg, body("item kg", "KG", "10")).andExpect(status().isConflict());
        // metacharacters are stored verbatim as inert text
        send("POST", "/api/rate-card", reg, body("<img src=x onerror=alert(1)> ' OR 1=1 --", "KG", "10")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.canonicalName").value("<img src=x onerror=alert(1)> ' OR 1=1 --"));
        // bad query params
        mvc.perform(get("/api/rate-card?active=maybe").header("Authorization", TestData.bearer(reg))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/rate-card?inStock=zzz").header("Authorization", TestData.bearer(reg))).andExpect(status().isBadRequest());
    }

    @Test
    void searchFilterAndInStockFilter() throws Exception {
        JsonNode reg = shopkeeper();
        TestData.item(mvc, reg, "Basmati Rice", "KG", "90.00");
        long sugar = TestData.item(mvc, reg, "Sugar", "KG", "44.00").get("id").asLong();
        var oos = body("Sugar", "KG", "44.00"); oos.put("inStock", false);
        send("PUT", "/api/rate-card/" + sugar, reg, oos).andExpect(status().isOk());

        mvc.perform(get("/api/rate-card?q=RICE").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/rate-card?q=ARHAR").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(1)); // alias match (Sugar's aliases were replaced by the PUT)
        mvc.perform(get("/api/rate-card?q=%25").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(0)); // '%' is literal text
        mvc.perform(get("/api/rate-card?inStock=false").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/rate-card?inStock=true").header("Authorization", TestData.bearer(reg))).andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    void rateChangeNeverMutatesExistingParchiSnapshots() throws Exception {
        JsonNode reg = shopkeeper();
        String slug = reg.get("shop").get("shopSlug").asText();
        long id = TestData.item(mvc, reg, "Atta", "KG", "40.00").get("id").asLong();
        String res = TestData.post(mvc, "/api/public/shops/" + slug + "/parchis",
                TestData.parchi(TestData.line(id, "WEIGHT", "2", "KG", "2kg atta"))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long parchiId = TestData.JSON.readTree(res).get("parchiId").asLong();
        send("PUT", "/api/rate-card/" + id, reg, body("Atta", "KG", "99.00")).andExpect(status().isOk());
        var snap = jdbc.queryForMap("SELECT unit_rate_snapshot, estimated_line_total FROM parchi_lines WHERE parchi_order_id = ?", parchiId);
        assertThat((BigDecimal) snap.get("unit_rate_snapshot")).isEqualByComparingTo("40.00");
        assertThat((BigDecimal) snap.get("estimated_line_total")).isEqualByComparingTo("80.00");
    }

    @Test
    void aliasSearchMatchesNfcQueryAgainstNfdStorage() throws Exception {
        JsonNode reg = shopkeeper();
        // NFD "a" + combining acute, plus a ZWJ. Write stores NFC "á" with the joiner removed.
        String nfd = "d\u0061\u0301l";
        String nfc = "d\u00E1l";
        var created = body("Dal", "KG", "90.00");
        created.put("aliases", List.of(nfd + "\u200D"));
        String body = send("POST", "/api/rate-card", reg, created).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        JsonNode saved = TestData.JSON.readTree(body);
        assertThat(saved.get("aliases").get(0).asText()).isEqualTo(nfc);
        long id = saved.get("id").asLong();
        // A row written before normalisation still has to match an NFC query.
        jdbc.update("UPDATE rate_card_items SET aliases_json = ? WHERE id = ?", "[\"" + nfd + "\"]", id);
        mvc.perform(get("/api/rate-card").param("q", nfc).header("Authorization", TestData.bearer(reg)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id));
        // Precomposed ड़ and ड + nukta are the same alias once both sides are folded.
        String precomposed = "\u095C\u093E\u0932";
        jdbc.update("UPDATE rate_card_items SET aliases_json = ? WHERE id = ?", "[\"" + precomposed + "\"]", id);
        mvc.perform(get("/api/rate-card").param("q", "\u0921\u093C\u093E\u0932").header("Authorization", TestData.bearer(reg)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id));
    }
}
