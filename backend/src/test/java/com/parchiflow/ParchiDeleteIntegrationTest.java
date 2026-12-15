package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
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

/**
 * Soft delete: the owning shopkeeper hides a parchi. The row stays, udhaar is append-only,
 * and a foreign id is the same 404 as a missing one. Bearer API, same as the other writes (CSRF disabled).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ParchiDeleteIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private JsonNode shop() throws Exception {
        return TestData.register(mvc, TestData.registerBody(TestData.phone()));
    }

    private static String slug(JsonNode reg) {
        return reg.get("shop").get("shopSlug").asText();
    }

    private JsonNode body(ResultActions r) throws Exception {
        return TestData.JSON.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, JsonNode reg, Object json) throws Exception {
        if (reg != null) b.header("Authorization", TestData.bearer(reg));
        if (json != null) b.contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsString(json));
        return mvc.perform(b);
    }

    private JsonNode guest(JsonNode reg, String name, String phone) throws Exception {
        long salt = TestData.item(mvc, reg, "Salt " + name, "KG", "20.00").get("id").asLong();
        Map<String, Object> p = TestData.parchi(TestData.line(salt, "WEIGHT", "1", "KG", "1 kg salt " + name));
        p.put("customerName", name);
        if (phone != null) p.put("customerPhone", phone);
        return body(send(post("/api/public/shops/" + slug(reg) + "/parchis"), null, p).andExpect(status().isCreated()));
    }

    private static String norm(String raw) {
        return raw.replaceAll("\"timestamp\":\"[^\"]*\",?", "").replaceAll("/api/(public/)?parchis/\\d+", "/api/parchis/X");
    }

    @Test
    void ownerDeleteHidesListDetailGuestAndDuplicateCountAndWritesAudit() throws Exception {
        JsonNode a = shop();
        long shopId = a.get("shop").get("id").asLong();
        JsonNode created = guest(a, "Secret Buyer", "9876543210");
        long id = created.get("parchiId").asLong();
        String token = created.get("guestToken").asText();
        JsonNode kept = guest(a, "Keep Me", null);
        long keptId = kept.get("parchiId").asLong();

        // Same content while the first slip is still visible counts as a duplicate.
        long salt = jdbc.queryForObject("SELECT rate_card_item_id FROM parchi_lines WHERE parchi_order_id = ?", Long.class, id);
        Map<String, Object> again = TestData.parchi(TestData.line(salt, "WEIGHT", "1", "KG", "1 kg salt Secret Buyer"));
        again.put("customerName", "Other");
        again.put("customerPhone", "9876543210");
        JsonNode dup = body(send(post("/api/public/shops/" + slug(a) + "/parchis"), null, again).andExpect(status().isCreated()));
        assertThat(dup.get("duplicateWarning").asBoolean()).isTrue();
        long dupId = dup.get("parchiId").asLong();

        mvc.perform(get("/api/parchis").header("Authorization", TestData.bearer(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3));

        mvc.perform(delete("/api/parchis/" + id).header("Authorization", TestData.bearer(a))).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT CASE WHEN deleted_at IS NULL THEN 0 ELSE 1 END FROM parchi_orders WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM parchi_lines WHERE parchi_order_id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT customer_name FROM parchi_orders WHERE id = ?", String.class, id)).isEqualTo("Secret Buyer");

        mvc.perform(get("/api/parchis").header("Authorization", TestData.bearer(a))).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/parchis?status=ESTIMATED").header("Authorization", TestData.bearer(a)))
                .andExpect(jsonPath("$.length()").value(2));
        String list = mvc.perform(get("/api/parchis").header("Authorization", TestData.bearer(a))).andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain("Secret Buyer").contains("Keep Me");

        mvc.perform(get("/api/parchis/" + id).header("Authorization", TestData.bearer(a))).andExpect(status().isNotFound());
        mvc.perform(put("/api/parchis/" + id + "/reconcile").header("Authorization", TestData.bearer(a))
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0,\"finalize\":true}")).andExpect(status().isNotFound());

        String guestGone = mvc.perform(get("/api/public/parchis/" + id).header("X-Parchi-Token", token))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String guestMissing = mvc.perform(get("/api/public/parchis/999999999").header("X-Parchi-Token", token))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(guestGone).contains("Parchi not found").doesNotContain("Secret Buyer").doesNotContain("9876543210");
        assertThat(norm(guestGone)).isEqualTo(norm(guestMissing));

        // Second delete is a 404, identical to an unknown id, and does not write a second audit row.
        String second = mvc.perform(delete("/api/parchis/" + id).header("Authorization", TestData.bearer(a)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String missing = mvc.perform(delete("/api/parchis/999999999").header("Authorization", TestData.bearer(a)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(norm(second)).isEqualTo(norm(missing));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE shop_id = ? AND event_type = 'PARCHI_DELETED'", Integer.class, shopId)).isEqualTo(1);
        String meta = jdbc.queryForObject("SELECT metadata_json FROM audit_logs WHERE shop_id = ? AND event_type = 'PARCHI_DELETED'", String.class, shopId);
        assertThat(meta).contains("\"parchiId\":" + id).contains("\"udhaarKept\":false")
                .doesNotContain("Secret Buyer").doesNotContain("9876543210").doesNotContain(token);

        // Hide the still-visible twin, then the same content no longer counts as a duplicate.
        mvc.perform(delete("/api/parchis/" + dupId).header("Authorization", TestData.bearer(a))).andExpect(status().isNoContent());
        assertThat(body(send(post("/api/public/shops/" + slug(a) + "/parchis"), null, again).andExpect(status().isCreated()))
                .get("duplicateWarning").asBoolean()).isFalse();

        mvc.perform(get("/api/parchis/" + keptId).header("Authorization", TestData.bearer(a))).andExpect(status().isOk())
                .andExpect(jsonPath("$.customerName").value("Keep Me"));
    }

    @Test
    void otherShopAndAnonymousGetNoOracle() throws Exception {
        JsonNode a = shop();
        JsonNode b = shop();
        JsonNode created = guest(a, "A Only Customer", "9123456789");
        long id = created.get("parchiId").asLong();

        mvc.perform(delete("/api/parchis/" + id)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Authentication required"));
        String foreign = mvc.perform(delete("/api/parchis/" + id).header("Authorization", TestData.bearer(b)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        String missing = mvc.perform(delete("/api/parchis/999999998").header("Authorization", TestData.bearer(b)))
                .andExpect(status().isNotFound()).andReturn().getResponse().getContentAsString();
        assertThat(foreign).doesNotContain("A Only Customer").doesNotContain("Forbidden");
        assertThat(norm(foreign)).isEqualTo(norm(missing));

        assertThat(jdbc.queryForObject("SELECT CASE WHEN deleted_at IS NULL THEN 0 ELSE 1 END FROM parchi_orders WHERE id = ?", Integer.class, id)).isZero();
        mvc.perform(get("/api/public/parchis/" + id).header("X-Parchi-Token", created.get("guestToken").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.customerName").value("A Only Customer"));
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_logs WHERE shop_id = ? AND event_type = 'PARCHI_DELETED'", Integer.class, b.get("shop").get("id").asLong())).isZero();
    }

    @Test
    void deleteKeepsUdhaarLedgerAndBlocksANewLinkToTheHiddenSlip() throws Exception {
        JsonNode a = shop();
        long shopId = a.get("shop").get("id").asLong();
        JsonNode created = guest(a, "Ramu Udhaar", "9988776655");
        long id = created.get("parchiId").asLong();
        send(put("/api/parchis/" + id + "/reconcile"), a, Map.of("version", 0, "finalize", true)).andExpect(status().isOk());
        JsonNode debit = body(send(post("/api/udhaar"), a, Map.of("parchiOrderId", id, "amount", new BigDecimal("20.00"), "customerPhone", "9988776655"))
                .andExpect(status().isCreated()));
        long debitId = debit.get("id").asLong();
        List<Map<String, Object>> before = ledger(shopId);

        mvc.perform(delete("/api/parchis/" + id).header("Authorization", TestData.bearer(a))).andExpect(status().isNoContent());

        assertThat(ledger(shopId)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ?", Integer.class, shopId)).isEqualTo(before.size());
        JsonNode ledger = body(send(get("/api/udhaar"), a, null));
        assertThat(ledger.get("totalOutstanding").decimalValue()).isEqualByComparingTo("20.00");
        assertThat(ledger.get("customers").get(0).get("customerName").asText()).isEqualTo("Ramu Udhaar");

        String meta = jdbc.queryForObject("SELECT metadata_json FROM audit_logs WHERE shop_id = ? AND event_type = 'PARCHI_DELETED'", String.class, shopId);
        assertThat(meta).contains("\"udhaarKept\":true").doesNotContain("9988776655");

        int rows = jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ?", Integer.class, shopId);
        send(post("/api/udhaar"), a, Map.of("parchiOrderId", id, "amount", new BigDecimal("5.00"))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ?", Integer.class, shopId)).isEqualTo(rows);

        JsonNode credit = body(send(patch("/api/udhaar/" + debitId + "/settle"), a, Map.of("amount", new BigDecimal("5.00"))).andExpect(status().isOk()));
        assertThat(credit.get("entryType").asText()).isEqualTo("CREDIT");
        assertThat(credit.get("balanceAfter").decimalValue()).isEqualByComparingTo("15.00");
        Map<String, Object> original = jdbc.queryForMap("SELECT entry_type, amount, balance_after, status FROM udhaar_records WHERE id = ?", debitId);
        assertThat(original.get("entry_type")).isEqualTo("DEBIT");
        assertThat((BigDecimal) original.get("amount")).isEqualByComparingTo("20.00");
        assertThat((BigDecimal) original.get("balance_after")).isEqualByComparingTo("20.00");
        assertThat(original.get("status")).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT CASE WHEN deleted_at IS NULL THEN 0 ELSE 1 END FROM parchi_orders WHERE id = ?", Integer.class, id)).isEqualTo(1);
        mvc.perform(get("/api/parchis").header("Authorization", TestData.bearer(a))).andExpect(jsonPath("$.length()").value(0));
        assertThat(body(send(get("/api/udhaar"), a, null)).get("totalOutstanding").decimalValue()).isEqualByComparingTo("15.00");
    }

    private List<Map<String, Object>> ledger(long shopId) {
        return jdbc.queryForList("SELECT id, entry_type, amount, balance_after, status, parchi_order_id, note FROM udhaar_records WHERE shop_id = ? ORDER BY id", shopId);
    }
}
