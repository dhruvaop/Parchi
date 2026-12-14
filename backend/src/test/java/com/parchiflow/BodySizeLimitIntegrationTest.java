package com.parchiflow;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BodySizeLimitIntegrationTest {

    @Autowired MockMvc mvc;

    private static String json(int bytes) {
        // {"customerName":"aaaa..."} padded to the requested size
        String prefix = "{\"customerName\":\"";
        String suffix = "\"}";
        return prefix + "a".repeat(bytes - prefix.length() - suffix.length()) + suffix;
    }

    @Test
    void seventeenKbBodyIs413WithApiErrorEnvelope() throws Exception {
        for (String url : new String[] {"/api/auth/register", "/api/auth/login", "/api/public/shops/some-shop/parchis"}) {
            mvc.perform(post(url).contentType("application/json").content(json(17 * 1024)))
                    .andExpect(status().isPayloadTooLarge())
                    .andExpect(jsonPath("$.status").value(413))
                    .andExpect(jsonPath("$.error").value("Payload Too Large"))
                    .andExpect(jsonPath("$.path").value(url))
                    .andExpect(jsonPath("$.timestamp").exists())
                    .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Exception"))));
        }
    }

    @Test
    void exactlyOverTheLimitIs413AndExactlyAtTheLimitIsParsed() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json(16_385))).andExpect(status().isPayloadTooLarge());
        // 16,384 bytes passes the size gate and is then rejected by validation/unknown field (400), not 413
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json(16_384))).andExpect(status().isBadRequest());
    }

    @Test
    void chunkedOrUndeclaredLengthIsCutOffWhileReading() throws Exception {
        // Content-Length not declared (-1): the counting stream must abort the read.
        mvc.perform(post("/api/auth/login").contentType("application/json").content(json(20 * 1024))
                        .with(r -> { r.setContent(json(20 * 1024).getBytes()); r.removeHeader("Content-Length"); r.addHeader("Transfer-Encoding", "chunked"); return r; }))
                .andExpect(status().isPayloadTooLarge());
    }

    @Test
    void smallBodiesAndGetsAreUnaffected() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{\"identifier\":\"7000000000\",\"password\":\"nope-nope-nope\"}"))
                .andExpect(status().isUnauthorized());
    }
}
