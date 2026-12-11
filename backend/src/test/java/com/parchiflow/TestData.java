package com.parchiflow;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Shared helpers. Counters are static so every test class (same JVM, shared in-memory DB) gets unique identities. */
public final class TestData {
    public static final ObjectMapper JSON = new ObjectMapper();
    private static final AtomicLong SEQ = new AtomicLong(1_000_000);
    public static final String PASSWORD = "Sup3r-Secret-pw";

    private TestData() {}

    public static String phone() {
        return "7" + String.format("%09d", SEQ.incrementAndGet());
    }

    public static String email() {
        return "owner" + SEQ.incrementAndGet() + "@example.com";
    }

    public static Map<String, Object> registerBody(String phone) {
        long n = SEQ.incrementAndGet();
        return new java.util.LinkedHashMap<>(Map.of(
                "phone", phone, "password", PASSWORD, "ownerName", "Ramesh " + n, "shopName", "Ramesh Kirana " + n));
    }

    public static ResultActions post(MockMvc mvc, String url, Object body) throws Exception {
        return mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)));
    }

    /** Registers a fresh shopkeeper and returns the parsed 201 body. */
    public static JsonNode register(MockMvc mvc, Map<String, Object> body) throws Exception {
        String s = post(mvc, "/api/auth/register", body).andReturn().getResponse().getContentAsString();
        return JSON.readTree(s);
    }

    public static String bearer(JsonNode reg) {
        return "Bearer " + reg.get("accessToken").asText();
    }

    /** Creates a rate-card item as the given shopkeeper and returns the 201 body. */
    public static JsonNode item(MockMvc mvc, JsonNode reg, String name, String unit, String rate) throws Exception {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("canonicalName", name);
        body.put("aliases", java.util.List.of(name.toLowerCase() + "-alias"));
        body.put("baseUnit", unit);
        body.put("ratePerBaseUnit", new java.math.BigDecimal(rate));
        String s = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/rate-card")
                        .header("Authorization", bearer(reg)).contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsString(body)))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JSON.readTree(s);
    }

    public static Map<String, Object> line(Long itemId, String type, String qty, String unit, String raw) {
        Map<String, Object> l = new java.util.LinkedHashMap<>();
        l.put("rateCardItemId", itemId);
        l.put("rawLineText", raw);
        l.put("requestedType", type);
        l.put("requestedQty", new java.math.BigDecimal(qty));
        l.put("requestedUnit", unit);
        return l;
    }

    public static Map<String, Object> parchi(Map<String, Object>... lines) {
        Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("customerName", "Ramesh");
        m.put("lines", java.util.List.of(lines));
        return m;
    }
}
