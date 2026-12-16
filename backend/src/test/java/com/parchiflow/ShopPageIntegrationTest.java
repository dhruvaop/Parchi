package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Shop page positions stay inside the caller's shop. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ShopPageIntegrationTest {
    @Autowired MockMvc mvc;

    @Test
    void ownerOnlyLayoutAndPublicPage() throws Exception {
        JsonNode a = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        JsonNode b = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long itemA = TestData.item(mvc, a, "Atta", "KG", "42.00").get("id").asLong();
        long itemB = TestData.item(mvc, b, "Sugar", "KG", "45.00").get("id").asLong();
        var body = Map.of("sections", List.of(
                Map.of("key", "TODAYS_RATES", "enabled", true, "itemIds", List.of(itemA)),
                Map.of("key", "POPULAR", "enabled", false, "itemIds", List.of())));
        mvc.perform(put("/api/shop/page").header("Authorization", TestData.bearer(a))
                        .contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsBytes(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sections[0].itemIds[0]").value(itemA));
        mvc.perform(put("/api/shop/page").header("Authorization", TestData.bearer(b))
                        .contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsBytes(
                                Map.of("sections", List.of(
                                        Map.of("key", "TODAYS_RATES", "enabled", true, "itemIds", List.of(itemA)),
                                        Map.of("key", "POPULAR", "enabled", true, "itemIds", List.of()))))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/public/shops/" + a.get("shop").get("shopSlug").asText() + "/page"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].itemIds[0]").value(itemA));
        String mine = mvc.perform(get("/api/shop/page").header("Authorization", TestData.bearer(b)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(mine).doesNotContain(String.valueOf(itemA)).doesNotContain(String.valueOf(itemB));
    }
}
