package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Customers link their own parchis and cannot call shopkeeper APIs. Shopkeeper tokens cannot read a customer's list. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CustomerAccessIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void customerSeesOnlyOwnParchisAndRolesDoNotCross() throws Exception {
        JsonNode shop = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long item = TestData.item(mvc, shop, "Toor Dal", "KG", "160.00").get("id").asLong();
        String slug = shop.get("shop").get("shopSlug").asText();

        JsonNode a = customer("Asha");
        JsonNode b = customer("Bina");
        JsonNode guest = submit(slug, item, "Guest", null);
        JsonNode owned = submit(slug, item, "Asha", a.get("accessToken").asText());

        assertThat(jdbc.queryForObject("SELECT customer_user_id FROM parchi_orders WHERE id = ?", Long.class, guest.get("parchiId").asLong())).isNull();
        assertThat(jdbc.queryForObject("SELECT customer_user_id FROM parchi_orders WHERE id = ?", Long.class, owned.get("parchiId").asLong()))
                .isEqualTo(a.get("user").get("id").asLong());
        mvc.perform(get("/api/public/parchis/" + guest.get("parchiId").asLong()).header("X-Parchi-Token", guest.get("guestToken").asText()))
                .andExpect(status().isOk());

        mvc.perform(get("/api/customer/parchis").header("Authorization", "Bearer " + a.get("accessToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].shopSlug").value(slug))
                .andExpect(jsonPath("$[0].parchiId").value(owned.get("parchiId").asLong()));
        mvc.perform(get("/api/customer/parchis").header("Authorization", "Bearer " + b.get("accessToken").asText()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));

        mvc.perform(get("/api/parchis").header("Authorization", "Bearer " + a.get("accessToken").asText())).andExpect(status().isForbidden());
        mvc.perform(get("/api/shop/me").header("Authorization", "Bearer " + a.get("accessToken").asText())).andExpect(status().isForbidden());
        mvc.perform(get("/api/rate-card").header("Authorization", "Bearer " + a.get("accessToken").asText())).andExpect(status().isForbidden());
        mvc.perform(get("/api/insights").header("Authorization", "Bearer " + a.get("accessToken").asText())).andExpect(status().isForbidden());
        mvc.perform(get("/api/customer/parchis").header("Authorization", TestData.bearer(shop))).andExpect(status().isForbidden());
    }

    private JsonNode customer(String name) throws Exception {
        String body = TestData.JSON.writeValueAsString(Map.of("name", name, "phone", TestData.phone(), "password", TestData.PASSWORD));
        String json = mvc.perform(post("/api/auth/customer/register").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        JsonNode node = TestData.JSON.readTree(json);
        assertThat(node.get("user").get("role").asText()).isEqualTo("CUSTOMER");
        assertThat(node.has("shop")).isFalse();
        return node;
    }

    private JsonNode submit(String slug, long item, String name, String bearer) throws Exception {
        var req = post("/api/public/shops/" + slug + "/parchis").contentType(MediaType.APPLICATION_JSON)
                .content(TestData.JSON.writeValueAsBytes(TestData.parchi(TestData.line(item, "WEIGHT", "1", "KG", "1 kg dal"))));
        var built = mvc.perform(bearer == null ? req : req.header("Authorization", "Bearer " + bearer));
        // customerName in TestData.parchi is Ramesh; override by rebuilding
        return TestData.JSON.readTree(built.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }
}
