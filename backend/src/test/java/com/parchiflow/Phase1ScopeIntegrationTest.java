package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/** Deferred payment, udhaar, WhatsApp and AI routes are not mapped. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Phase1ScopeIntegrationTest {
    private static final Pattern DEFERRED = Pattern.compile("(?i)(payment|razorpay|udhaar|whatsapp|llm|openai|gpt)|(?i)(^|[/_.#-])ai([/_.#-]|$)");

    @Autowired MockMvc mvc;
    @Autowired RequestMappingHandlerMapping mappings;

    @Test
    void routeInventoryHasNoDeferredEndpoints() {
        mappings.getHandlerMethods().forEach((info, method) -> {
            String patterns = String.valueOf(info.getPathPatternsCondition());
            String name = method.getBeanType().getSimpleName() + "#" + method.getMethod().getName();
            assertThat(patterns + " " + name).doesNotContainPattern(DEFERRED);
        });
    }

    @Test
    void deferredPathsAre404WhenAuthenticated() throws Exception {
        String token = TestData.bearer(TestData.register(mvc, TestData.registerBody(TestData.phone())));
        for (var call : List.of(
                get("/api/udhaar"), post("/api/udhaar"), patch("/api/udhaar/1/settle"),
                post("/api/udhaar/x/payments"), patch("/api/parchis/1/payment-status"),
                get("/api/payments"), post("/api/whatsapp/send"), post("/api/whatsapp/webhook"),
                post("/api/ai/parse"), post("/api/llm"))) {
            mvc.perform(call.header("Authorization", token)).andExpect(status().isNotFound());
        }
    }

    @Test
    void deferredPathsAre401WhenAnonymous() throws Exception {
        for (String path : List.of("/api/udhaar", "/api/payments", "/api/whatsapp/send", "/api/ai/parse", "/api/llm")) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void noDeferredConfig() throws Exception {
        String yml = Files.readString(Path.of("src/main/resources/application.yml"));
        String env = Files.readString(Path.of("../.env.example"));
        assertThat(yml + env).doesNotContain("app.ai").doesNotContain("AI_ENABLED").doesNotContain("OPENAI");
    }
}
