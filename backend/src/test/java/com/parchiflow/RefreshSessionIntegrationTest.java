package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/** Refresh cookie: rotation, reuse detection, and Origin checks. The access token stays out of the cookie. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RefreshSessionIntegrationTest {
    private static final String ORIGIN = "http://localhost:5173";

    @Autowired MockMvc mvc;

    @Test
    void refreshRotatesAndReuseRevokesTheFamily() throws Exception {
        MvcResult registered = register();
        String first = cookie(registered, "pf_refresh");
        String xsrf = cookie(registered, "XSRF-TOKEN");
        MvcResult rotated = refresh(first, xsrf).andExpect(status().isOk()).andReturn();
        String second = cookie(rotated, "pf_refresh");
        assertThat(second).isNotEqualTo(first);
        assertThat(rotated.getResponse().getContentAsString()).contains("accessToken").doesNotContain(second);
        assertThat(rotated.getResponse().getHeader("Set-Cookie")).doesNotContain("accessToken");

        refresh(first, xsrf).andExpect(status().isUnauthorized());
        refresh(second, xsrf).andExpect(status().isUnauthorized());
    }

    @Test
    void foreignOriginDoesNotRotateAndLogoutRevokes() throws Exception {
        MvcResult registered = register();
        String token = cookie(registered, "pf_refresh");
        String xsrf = cookie(registered, "XSRF-TOKEN");
        refresh(token, xsrf, "https://evil.example").andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("pf_refresh", token), new Cookie("XSRF-TOKEN", xsrf))
                .header("X-XSRF-TOKEN", xsrf)).andExpect(status().isForbidden());
        MvcResult ok = refresh(token, xsrf).andExpect(status().isOk()).andReturn();
        String next = cookie(ok, "pf_refresh");
        mvc.perform(post("/api/auth/logout").cookie(new Cookie("pf_refresh", next), new Cookie("XSRF-TOKEN", xsrf))
                .header("Origin", "https://evil.example").header("X-XSRF-TOKEN", xsrf)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").cookie(new Cookie("pf_refresh", next), new Cookie("XSRF-TOKEN", xsrf))
                .header("Origin", ORIGIN).header("X-XSRF-TOKEN", xsrf)).andExpect(status().isNoContent());
        refresh(next, xsrf).andExpect(status().isUnauthorized());
    }

    @Test
    void missingOrWrongCsrfDoesNotRotate() throws Exception {
        MvcResult registered = register();
        String token = cookie(registered, "pf_refresh");
        String xsrf = cookie(registered, "XSRF-TOKEN");
        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("pf_refresh", token), new Cookie("XSRF-TOKEN", xsrf))
                .header("Origin", ORIGIN)).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/refresh").cookie(new Cookie("pf_refresh", token), new Cookie("XSRF-TOKEN", xsrf))
                .header("Origin", ORIGIN).header("X-XSRF-TOKEN", "not-the-token")).andExpect(status().isForbidden());
        MvcResult rotated = refresh(token, xsrf).andExpect(status().isOk()).andReturn();
        assertThat(cookie(rotated, "pf_refresh")).isNotEqualTo(token);
    }

    @Test
    void concurrentRefreshOneWinsAndReuseRevokesTheFamily() throws Exception {
        MvcResult registered = register();
        String token = cookie(registered, "pf_refresh");
        String xsrf = cookie(registered, "XSRF-TOKEN");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> call = () -> refresh(token, xsrf).andReturn();
            Future<MvcResult> first = pool.submit(call);
            Future<MvcResult> second = pool.submit(call);
            List<Integer> codes = new ArrayList<>();
            String winner = null;
            for (MvcResult result : List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS))) {
                codes.add(result.getResponse().getStatus());
                if (result.getResponse().getStatus() == 200) winner = cookie(result, "pf_refresh");
            }
            assertThat(codes).containsExactlyInAnyOrder(200, 401);
            assertThat(winner).isNotNull();
            refresh(token, xsrf).andExpect(status().isUnauthorized());
            refresh(winner, xsrf).andExpect(status().isUnauthorized());
        } finally {
            pool.shutdownNow();
        }
    }

    private MvcResult register() throws Exception {
        MvcResult result = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsBytes(TestData.registerBody(TestData.phone()))))
                .andExpect(status().isCreated()).andReturn();
        String set = String.join("\n", result.getResponse().getHeaders("Set-Cookie"));
        assertThat(set).contains("pf_refresh=").contains("HttpOnly").contains("Secure").contains("SameSite=None").contains("Path=/api/auth");
        assertThat(set).contains("Max-Age=604800");
        return result;
    }

    private org.springframework.test.web.servlet.ResultActions refresh(String token, String xsrf) throws Exception {
        return refresh(token, xsrf, ORIGIN);
    }

    private org.springframework.test.web.servlet.ResultActions refresh(String token, String xsrf, String origin) throws Exception {
        return mvc.perform(post("/api/auth/refresh").cookie(new Cookie("pf_refresh", token), new Cookie("XSRF-TOKEN", xsrf))
                .header("Origin", origin).header("X-XSRF-TOKEN", xsrf));
    }

    private static String cookie(MvcResult result, String name) {
        for (String set : result.getResponse().getHeaders("Set-Cookie")) {
            String prefix = name + "=";
            if (set.startsWith(prefix)) return set.substring(prefix.length(), set.indexOf(';', prefix.length()));
        }
        throw new AssertionError(name + " missing");
    }
}
