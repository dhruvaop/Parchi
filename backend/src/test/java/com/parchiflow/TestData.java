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
}
