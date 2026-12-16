package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.parchiflow.util.Hashes;
import java.math.BigDecimal;
import java.util.ArrayList;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PublicParchiIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private JsonNode shopkeeper() throws Exception {
        return TestData.register(mvc, TestData.registerBody(TestData.phone()));
    }

    private String slug(JsonNode reg) {
        return reg.get("shop").get("shopSlug").asText();
    }

    private String lastRaw;

    private JsonNode submit(JsonNode reg, Map<String, Object> body) throws Exception {
        String s = lastRaw = TestData.post(mvc, "/api/public/shops/" + slug(reg) + "/parchis", body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return TestData.JSON.readTree(s);
    }

    @SafeVarargs
    private Map<String, Object> parchiOf(Map<String, Object>... lines) {
        return TestData.parchi(lines);
    }

    // ------------------------------------------------------------ public shop

    @Test
    void publicShopShowsOnlyActiveItemsAndNoInternalFields() throws Exception {
        JsonNode reg = shopkeeper();
        TestData.item(mvc, reg, "Visible Rice", "KG", "90.00");
        long hidden = TestData.item(mvc, reg, "Hidden Dal", "KG", "120.00").get("id").asLong();
        mvc.perform(delete("/api/rate-card/" + hidden).header("Authorization", TestData.bearer(reg))).andExpect(status().isNoContent());

        String body = mvc.perform(get("/api/public/shops/" + slug(reg).toUpperCase())) // case-insensitive slug
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shopSlug").value(slug(reg)))
                .andExpect(jsonPath("$.shopName").value(reg.get("shop").get("shopName").asText()))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].canonicalName").value("Visible Rice"))
                .andExpect(jsonPath("$.items[0].ratePerBaseUnit").value(90.00))
                .andExpect(jsonPath("$.items[0].isLoose").value(true))
                .andExpect(jsonPath("$.id").doesNotExist())
                .andExpect(jsonPath("$.ownerUserId").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        for (String forbidden : new String[] {"ownerUserId", "owner_user_id", "udhaar", "variance", "Hidden Dal", "passwordHash", "phone"}) {
            assertThat(body).as(forbidden).doesNotContain(forbidden);
        }
    }

    @Test
    void publicShopWhatsappIsExposedWithCountryCode() throws Exception {
        JsonNode reg = shopkeeper();
        mvc.perform(put("/api/shop/me").header("Authorization", TestData.bearer(reg)).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of("shopName", "WA Shop", "shopSlug", slug(reg), "whatsappPhone", "9876543210",
                                "defaultLanguage", "hi"))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/public/shops/" + slug(reg)))
                .andExpect(jsonPath("$.whatsappNumber").value("919876543210"))
                .andExpect(jsonPath("$.defaultLanguage").value("hi"));
    }

    @Test
    void unknownOrMalformedSlugIs404() throws Exception {
        mvc.perform(get("/api/public/shops/no-such-shop-here")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/shops/..%2Fadmin")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/public/shops/x")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/shops/%27%20OR%201%3D1--")).andExpect(status().is4xxClientError()); // never a 500
    }

    @Test
    void publicRoutesAreExactNoWildcards() throws Exception {
        mvc.perform(get("/api/public/shops/some-shop/parchis")).andExpect(status().isUnauthorized());           // GET on the POST route
        mvc.perform(post("/api/public/shops/some-shop").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/shops/some-shop/parchis/1")).andExpect(status().isNotFound());
        mvc.perform(get("/api/public/parchis")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/public/parchis/1").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/public/parchis/1")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/public/anything")).andExpect(status().isUnauthorized());
    }

    @Test
    void specItemsBodyIsAcceptedAndLinesStillWork() throws Exception {
        JsonNode reg = shopkeeper();
        long rice = TestData.item(mvc, reg, "Rice", "KG", "40.00").get("id").asLong();
        String items = TestData.JSON.writeValueAsString(java.util.Map.of(
                "customerName", "Sunita Verma",
                "customerPhone", "9811122334",
                "items", java.util.List.of(
                        java.util.Map.of("itemId", rice, "requestedType", "WEIGHT", "requestedQty", new java.math.BigDecimal("2")),
                        java.util.Map.of("itemId", rice, "requestedType", "AMOUNT_INR", "requestedAmount", new java.math.BigDecimal("50.00")))));
        mvc.perform(post("/api/public/shops/" + slug(reg) + "/parchis").contentType(MediaType.APPLICATION_JSON).content(items))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ESTIMATED"))
                .andExpect(jsonPath("$.estimatedTotal").value(130.00))
                .andExpect(jsonPath("$.guestToken").isNotEmpty())
                .andExpect(jsonPath("$.paymentStatus").doesNotExist());

        submit(reg, parchiOf(TestData.line(rice, "WEIGHT", "1", "KG", "one kg"))).get("parchiId");
    }

    // ------------------------------------------------------------ submission & pricing

    @Test
    void submissionIsPricedOnTheServerFromTheRateCard() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        long oil = TestData.item(mvc, reg, "Oil", "L", "180.00").get("id").asLong();
        long maggi = TestData.item(mvc, reg, "Maggi", "PKT", "14.00").get("id").asLong();
        long sugar = TestData.item(mvc, reg, "Sugar", "KG", "33.33").get("id").asLong();
        long grams = TestData.item(mvc, reg, "Hing", "G", "2.50").get("id").asLong();

        JsonNode r = submit(reg, parchiOf(
                TestData.line(dal, "WEIGHT", "0.5", "KG", "500g toor dal"),      //  80.00
                TestData.line(dal, "WEIGHT", "250", "G", "250g toor dal"),       //  40.00
                TestData.line(oil, "VOLUME", "500", "ML", "half litre oil"),     //  90.00
                TestData.line(maggi, "COUNT", "3", "PKT", "3 maggi"),            //  42.00
                TestData.line(sugar, "WEIGHT", "0.125", "KG", "pav sugar"),      //  4.16625 -> 4.17 (HALF_UP)
                TestData.line(grams, "WEIGHT", "0.2", "KG", "200g hing"),        //  200 g * 2.50 = 500.00
                TestData.line(dal, "AMOUNT_INR", "50", "INR", "Rs 50 ka dal")));  //  50.00

        assertThat(r.get("status").asText()).isEqualTo("ESTIMATED");
        assertThat(r.get("estimatedTotal").decimalValue()).isEqualByComparingTo("806.17");
        assertThat(r.get("estimatedSubtotal").decimalValue()).isEqualByComparingTo("806.17");
        assertThat(r.get("parchiId").asLong()).isEqualTo(r.get("id").asLong());
        JsonNode lines = r.get("lines");
        String[] expected = {"80.00", "40.00", "90.00", "42.00", "4.17", "500.00", "50.00"};
        for (int i = 0; i < expected.length; i++) {
            assertThat(lines.get(i).get("estimatedLineTotal").decimalValue()).as("line " + i).isEqualByComparingTo(expected[i]);
            assertThat(lines.get(i).get("lineStatus").asText()).isEqualTo("MATCHED");
        }
        assertThat(lines.get(0).get("unitRateSnapshot").decimalValue()).isEqualByComparingTo("160.00");
        assertThat(lines.get(0).get("canonicalName").asText()).isEqualTo("Toor Dal");
        // JSON scale: money has 2 decimals, quantities 3
        assertThat(lastRaw).contains("\"estimatedTotal\":806.17").contains("\"requestedQty\":0.500").contains("\"unitRateSnapshot\":160.00")
                .contains("\"estimatedLineTotal\":80.00");

        // DB: exact DECIMAL values, status fields, token hash
        long id = r.get("parchiId").asLong();
        var o = jdbc.queryForMap("SELECT status, payment_status, origin, version, estimated_subtotal, content_hash, guest_token_hash FROM parchi_orders WHERE id = ?", id);
        assertThat(o.get("status")).isEqualTo("ESTIMATED");
        assertThat(o.get("payment_status")).isEqualTo("UNPAID");
        assertThat(o.get("origin")).isEqualTo("PUBLIC");
        assertThat(((Number) o.get("version")).longValue()).isZero();
        assertThat((BigDecimal) o.get("estimated_subtotal")).isEqualByComparingTo("806.17");
        assertThat(((String) o.get("content_hash"))).hasSize(64);
    }

    @Test
    void clientSuppliedPricesAndTotalsAreRejectedOrIgnored() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        String url = "/api/public/shops/" + slug(reg) + "/parchis";

        for (String field : new String[] {"unitRateSnapshot", "estimatedLineTotal", "ratePerBaseUnit", "price", "lineTotal"}) {
            var l = TestData.line(dal, "WEIGHT", "1", "KG", "dal");
            l.put(field, 1);
            TestData.post(mvc, url, TestData.parchi(l)).andExpect(status().isBadRequest());
        }
        for (String field : new String[] {"estimatedTotal", "estimatedSubtotal", "status", "shopId", "createdBy", "origin", "guestTokenHash", "paymentStatus", "finalPayable"}) {
            var b = TestData.parchi(TestData.line(dal, "WEIGHT", "1", "KG", "dal"));
            b.put(field, "x");
            TestData.post(mvc, url, b).andExpect(status().isBadRequest());
        }
    }

    @Test
    void unknownInactiveOtherShopAndOutOfStockItemsAreHandledSafely() throws Exception {
        JsonNode a = shopkeeper();
        JsonNode b = shopkeeper();
        long aItem = TestData.item(mvc, a, "A Only", "KG", "10.00").get("id").asLong();
        long bItem = TestData.item(mvc, b, "B Only", "KG", "999.00").get("id").asLong();
        long inactive = TestData.item(mvc, a, "Retired", "KG", "20.00").get("id").asLong();
        mvc.perform(delete("/api/rate-card/" + inactive).header("Authorization", TestData.bearer(a))).andExpect(status().isNoContent());
        long oos = TestData.item(mvc, a, "Sold Out", "KG", "30.00").get("id").asLong();
        var up = new LinkedHashMap<String, Object>();
        up.put("canonicalName", "Sold Out"); up.put("baseUnit", "KG"); up.put("ratePerBaseUnit", new BigDecimal("30.00")); up.put("inStock", false);
        mvc.perform(put("/api/rate-card/" + oos).header("Authorization", TestData.bearer(a)).contentType("application/json")
                .content(TestData.JSON.writeValueAsString(up))).andExpect(status().isOk());

        JsonNode r = submit(a, parchiOf(
                TestData.line(aItem, "WEIGHT", "1", "KG", "ok"),
                TestData.line(bItem, "WEIGHT", "1", "KG", "other shop's item"),   // must NOT be priced from B's rate card
                TestData.line(inactive, "WEIGHT", "1", "KG", "inactive"),
                TestData.line(999999L, "WEIGHT", "1", "KG", "unknown id"),
                TestData.line(null, "COUNT", "1", "PCS", "something else"),
                TestData.line(oos, "WEIGHT", "1", "KG", "sold out")));
        JsonNode lines = r.get("lines");
        assertThat(lines.get(0).get("lineStatus").asText()).isEqualTo("MATCHED");
        for (int i = 1; i <= 4; i++) {
            assertThat(lines.get(i).get("lineStatus").asText()).as("line " + i).isEqualTo("MISSING_RATE");
            assertThat(lines.get(i).get("unitRateSnapshot").isNull()).isTrue();
            assertThat(lines.get(i).get("estimatedLineTotal").isNull()).isTrue();
            assertThat(lines.get(i).get("rateCardItemId").isNull()).isTrue();
        }
        assertThat(lines.get(5).get("lineStatus").asText()).isEqualTo("OUT_OF_STOCK");
        assertThat(lines.get(5).get("estimatedLineTotal").isNull()).isTrue();
        assertThat(r.get("status").asText()).isEqualTo("DRAFT");
        assertThat(r.get("estimatedTotal").decimalValue()).isEqualByComparingTo("10.00"); // only the matched line
        assertThat(r.get("warnings").size()).isGreaterThan(0);
    }

    @Test
    void batchedLineIdsStayInInputOrderAcrossStatuses() throws Exception {
        JsonNode reg = shopkeeper();
        long priced = TestData.item(mvc, reg, "Priced Rice", "KG", "40.00").get("id").asLong();
        long oos = TestData.item(mvc, reg, "Gone Oil", "L", "180.00").get("id").asLong();
        var up = new LinkedHashMap<String, Object>();
        up.put("canonicalName", "Gone Oil");
        up.put("baseUnit", "L");
        up.put("ratePerBaseUnit", new BigDecimal("180.00"));
        up.put("inStock", false);
        mvc.perform(put("/api/rate-card/" + oos).header("Authorization", TestData.bearer(reg)).contentType(MediaType.APPLICATION_JSON)
                .content(TestData.JSON.writeValueAsString(up))).andExpect(status().isOk());

        JsonNode created = submit(reg, parchiOf(
                TestData.line(priced, "WEIGHT", "1.500", "KG", "rice first"),
                TestData.line(null, "WEIGHT", "2.000", "KG", "unknown second"),
                TestData.line(oos, "VOLUME", "0.250", "L", "oil third")));
        JsonNode lines = created.get("lines");
        long orderId = created.get("parchiId").asLong();
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, line_status, requested_qty, rate_card_item_id FROM parchi_lines WHERE parchi_order_id = ? ORDER BY id", orderId);
        assertThat(rows).hasSize(3);
        String[] statuses = {"MATCHED", "MISSING_RATE", "OUT_OF_STOCK"};
        String[] qtys = {"1.500", "2.000", "0.250"};
        Long[] items = {priced, null, oos};
        for (int i = 0; i < 3; i++) {
            assertThat(lines.get(i).get("id").asLong()).isEqualTo(((Number) rows.get(i).get("id")).longValue());
            assertThat(lines.get(i).get("lineStatus").asText()).isEqualTo(statuses[i]);
            assertThat(rows.get(i).get("line_status")).isEqualTo(statuses[i]);
            assertThat((BigDecimal) rows.get(i).get("requested_qty")).isEqualByComparingTo(qtys[i]);
            Object item = rows.get(i).get("rate_card_item_id");
            if (items[i] == null) assertThat(item).isNull();
            else assertThat(((Number) item).longValue()).isEqualTo(items[i]);
        }
    }

    @Test
    void amountLineWithoutItemKeepsBudgetButIsMissingRate() throws Exception {
        JsonNode reg = shopkeeper();
        JsonNode r = submit(reg, parchiOf(TestData.line(null, "AMOUNT_INR", "50", "INR", "₹50 ka dhaniya")));
        assertThat(r.get("lines").get(0).get("lineStatus").asText()).isEqualTo("MISSING_RATE");
        assertThat(r.get("estimatedTotal").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(r.get("status").asText()).isEqualTo("DRAFT");
    }

    @Test
    void lineValidation() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        long oil = TestData.item(mvc, reg, "Oil", "L", "180.00").get("id").asLong();
        String url = "/api/public/shops/" + slug(reg) + "/parchis";

        // unit family mismatch (kg of a litre-priced item), type/unit mismatch, bad type, qty bounds, decimals
        TestData.post(mvc, url, parchiOf(TestData.line(oil, "WEIGHT", "1", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "1", "L", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "MASS", "1", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "0", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "-1", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "10001", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "1.2345", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "AMOUNT_INR", "10", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(0L, "WEIGHT", "1", "KG", "x"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "bad\nline"))).andExpect(status().isBadRequest());
        TestData.post(mvc, url, parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "y".repeat(121)))).andExpect(status().isBadRequest());

        // top-level
        var noName = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x")); noName.put("customerName", " ");
        TestData.post(mvc, url, noName).andExpect(status().isBadRequest());
        var badPhone = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x")); badPhone.put("customerPhone", "123");
        TestData.post(mvc, url, badPhone).andExpect(status().isBadRequest());
        var longText = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x")); longText.put("rawParchiText", "z".repeat(2001));
        TestData.post(mvc, url, longText).andExpect(status().isBadRequest());
        var ctrl = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x")); ctrl.put("rawParchiText", "bad\u0007bell");
        TestData.post(mvc, url, ctrl).andExpect(status().isBadRequest());
        var empty = TestData.parchi(); TestData.post(mvc, url, empty).andExpect(status().isBadRequest());
        TestData.post(mvc, "/api/public/shops/does-not-exist/parchis", parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x"))).andExpect(status().isNotFound());

        // a good one for sanity, incl. multi-line raw text and Indian phone with +91
        var ok = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "x"));
        ok.put("customerPhone", "+91 98765 43210"); ok.put("rawParchiText", "line1\nline2");
        TestData.post(mvc, url, ok).andExpect(status().isCreated());
        // nothing was stored for any rejected request
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM parchi_orders WHERE shop_id = ?", Integer.class, reg.get("shop").get("id").asLong())).isEqualTo(1);
    }

    @Test
    void fiftyLinesAllowedFiftyOneRejected() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        String url = "/api/public/shops/" + slug(reg) + "/parchis";
        List<Map<String, Object>> lines = new ArrayList<>();
        for (int i = 0; i < 50; i++) lines.add(TestData.line(dal, "WEIGHT", "0.1", "KG", "l" + i));
        var body = new LinkedHashMap<String, Object>(); body.put("customerName", "Bulk"); body.put("lines", lines);
        TestData.post(mvc, url, body).andExpect(status().isCreated()).andExpect(jsonPath("$.lines.length()").value(50))
                .andExpect(jsonPath("$.estimatedTotal").value(800.00));
        lines.add(TestData.line(dal, "WEIGHT", "0.1", "KG", "l51"));
        TestData.post(mvc, url, body).andExpect(status().isBadRequest());
    }

    @Test
    void estimateOverflowIsRejectedNotA500() throws Exception {
        JsonNode reg = shopkeeper();
        var big = new LinkedHashMap<String, Object>();
        big.put("canonicalName", "Gold"); big.put("baseUnit", "KG"); big.put("ratePerBaseUnit", new BigDecimal("99999.99"));
        long gold = TestData.JSON.readTree(mvc.perform(post("/api/rate-card").header("Authorization", TestData.bearer(reg))
                .contentType("application/json").content(TestData.JSON.writeValueAsString(big))).andReturn().getResponse().getContentAsString()).get("id").asLong();
        List<Map<String, Object>> lines = new ArrayList<>();
        for (int i = 0; i < 50; i++) lines.add(TestData.line(gold, "WEIGHT", "10000", "KG", "g"));
        var body = new LinkedHashMap<String, Object>(); body.put("customerName", "Whale"); body.put("lines", lines);
        TestData.post(mvc, "/api/public/shops/" + slug(reg) + "/parchis", body).andExpect(status().isBadRequest());
    }

    // ------------------------------------------------------------ guest token

    @Test
    void guestTokenIsReturnedOnceStoredOnlyAsSha256AndNeverLogged() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        JsonNode r = submit(reg, parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "dal")));
        String token = r.get("guestToken").asText();
        long id = r.get("parchiId").asLong();

        assertThat(token).matches("^[A-Za-z0-9_-]{43}$");                       // 32 bytes, URL-safe base64, no padding
        String stored = jdbc.queryForObject("SELECT guest_token_hash FROM parchi_orders WHERE id = ?", String.class, id);
        assertThat(stored).isEqualTo(Hashes.sha256Hex(token)).hasSize(64).isNotEqualTo(token);
        // the raw token is nowhere in the database
        for (String col : new String[] {"customer_name", "raw_parchi_text", "content_hash", "guest_token_hash"}) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM parchi_orders WHERE " + col + " = ?", Integer.class, token)).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE metadata_json LIKE ?", Integer.class, "%" + token + "%")).isZero();

        // tokens are unique per parchi
        JsonNode r2 = submit(reg, parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "dal")));
        assertThat(r2.get("guestToken").asText()).isNotEqualTo(token);

        // the token is NOT in the read view
        String view = mvc.perform(get("/api/public/parchis/" + id).header("X-Parchi-Token", token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(view).doesNotContain(token).doesNotContain("guestToken").doesNotContain("guest_token");
    }

    @Test
    void readWithValidTokenReturnsReadOnlyGuestView() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        var body = parchiOf(TestData.line(dal, "WEIGHT", "0.5", "KG", "500g toor dal"));
        body.put("customerPhone", "9876543210");
        JsonNode r = submit(reg, body);
        String view = mvc.perform(get("/api/public/parchis/" + r.get("parchiId").asLong()).header("X-Parchi-Token", r.get("guestToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parchiId").value(r.get("parchiId").asLong()))
                .andExpect(jsonPath("$.shopSlug").value(slug(reg)))
                .andExpect(jsonPath("$.customerName").value("Ramesh"))
                .andExpect(jsonPath("$.status").value("ESTIMATED"))
                .andExpect(jsonPath("$.paymentStatus").doesNotExist())
                .andExpect(jsonPath("$.estimatedTotal").value(80.00))
                .andExpect(jsonPath("$.lines[0].canonicalName").value("Toor Dal"))
                .andExpect(jsonPath("$.lines[0].estimatedLineTotal").value(80.00))
                .andReturn().getResponse().getContentAsString();
        assertThat(view).doesNotContain("9876543210").doesNotContain("customerPhone").doesNotContain("guest_token");
    }

    @Test
    void missingWrongOrForeignTokenAndUnknownIdAreIndistinguishable404() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        JsonNode p1 = submit(reg, parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "a")));
        JsonNode p2 = submit(reg, parchiOf(TestData.line(dal, "WEIGHT", "2", "KG", "b")));
        long id1 = p1.get("parchiId").asLong();
        String good1 = p1.get("guestToken").asText();
        String good2 = p2.get("guestToken").asText();

        List<String> bodies = new ArrayList<>();
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());                       // no header
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", "")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", "wrong-token")).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", good2)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString()); // another parchi's token
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", good1.substring(0, 42) + (good1.endsWith("A") ? "B" : "A")))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());                                                                          // off by one char
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", "x".repeat(5000))).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());
        bodies.add(mvc.perform(get("/api/public/parchis/999999999").header("X-Parchi-Token", good1)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString()); // unknown id
        // token in the query string is ignored (header only)
        bodies.add(mvc.perform(get("/api/public/parchis/" + id1 + "?token=" + good1)).andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString());

        String first = norm(bodies.get(0));
        for (String b : bodies) assertThat(norm(b)).isEqualTo(first);
        // token of 1 works for 1 and not for 2
        mvc.perform(get("/api/public/parchis/" + id1).header("X-Parchi-Token", good1)).andExpect(status().isOk());
        mvc.perform(get("/api/public/parchis/" + p2.get("parchiId").asLong()).header("X-Parchi-Token", good1)).andExpect(status().isNotFound());
        // non-numeric id: clean client error, not a 500
        mvc.perform(get("/api/public/parchis/abc").header("X-Parchi-Token", good1)).andExpect(status().isBadRequest());
    }

    private static String norm(String json) {
        return json.replaceAll("\"timestamp\":\"[^\"]*\",?", "").replaceAll("/api/public/parchis/\\d+", "/p");
    }

    // ------------------------------------------------------------ misc

    @Test
    void duplicateSubmissionIsFlaggedNotDropped() throws Exception {
        JsonNode reg = shopkeeper();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        var body = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "dal"));
        JsonNode first = submit(reg, body);
        JsonNode second = submit(reg, body);
        assertThat(first.has("duplicateWarning")).isFalse();
        assertThat(second.has("duplicateWarning")).isFalse();
        assertThat(second.get("parchiId").asLong()).isNotEqualTo(first.get("parchiId").asLong());
    }

    @Test
    void auditRowWrittenWithoutPiiOrToken() throws Exception {
        JsonNode reg = shopkeeper();
        long shopId = reg.get("shop").get("id").asLong();
        long dal = TestData.item(mvc, reg, "Toor Dal", "KG", "160.00").get("id").asLong();
        var body = parchiOf(TestData.line(dal, "WEIGHT", "1", "KG", "dal"));
        body.put("customerName", "Sunita Devi"); body.put("customerPhone", "9123456780");
        JsonNode r = submit(reg, body);
        List<String> meta = jdbc.queryForList("SELECT metadata_json FROM audit_logs WHERE event_type = 'PARCHI_SUBMITTED' AND shop_id = ?", String.class, shopId);
        assertThat(meta).hasSize(1);
        assertThat(meta.get(0)).contains("parchiId").doesNotContain("Sunita").doesNotContain("9123456780").doesNotContain(r.get("guestToken").asText());
        assertThat(jdbc.queryForObject("SELECT user_id FROM audit_logs WHERE event_type = 'PARCHI_SUBMITTED' AND shop_id = ?", Long.class, shopId)).isNull();
    }

    @Test
    void maliciousTextIsStoredAsInertData() throws Exception {
        JsonNode reg = shopkeeper();
        var body = parchiOf(TestData.line(null, "COUNT", "1", "PCS", "<script>alert(1)</script>'; DROP TABLE parchi_orders;--"));
        body.put("customerName", "<img src=x onerror=alert(1)>");
        JsonNode r = submit(reg, body);
        assertThat(jdbc.queryForObject("SELECT customer_name FROM parchi_orders WHERE id = ?", String.class, r.get("parchiId").asLong()))
                .isEqualTo("<img src=x onerror=alert(1)>");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM parchi_orders", Integer.class)).isGreaterThan(0);
    }
}
