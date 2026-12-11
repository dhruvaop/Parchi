package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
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
class ShopMeIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    private String bearer(JsonNode reg) {
        return "Bearer " + reg.get("accessToken").asText();
    }

    private Map<String, Object> update(String name, String slug) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shopName", name);
        m.put("shopSlug", slug);
        m.put("whatsappPhone", "9876500000");
        m.put("address", "12 MG Road, Pune");
        m.put("defaultLanguage", "hinglish");
        return m;
    }

    private ResultActions putShop(String auth, Object body) throws Exception {
        var req = put("/api/shop/me").contentType(MediaType.APPLICATION_JSON).content(TestData.JSON.writeValueAsString(body));
        if (auth != null) req.header("Authorization", auth);
        return mvc.perform(req);
    }

    @Test
    void getReturnsOwnShop() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        mvc.perform(get("/api/shop/me").header("Authorization", bearer(reg)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(reg.get("shop").get("id").asLong()))
                .andExpect(jsonPath("$.shopSlug").value(reg.get("shop").get("shopSlug").asText()));
    }

    @Test
    void unauthenticatedGetAndPutAre401() throws Exception {
        mvc.perform(get("/api/shop/me")).andExpect(status().isUnauthorized());
        putShop(null, update("X Shop", "x-shop-abc")).andExpect(status().isUnauthorized());
    }

    @Test
    void putUpdatesOwnShopAndWritesAudit() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long shopId = reg.get("shop").get("id").asLong();
        String slug = "my-new-slug-" + System.nanoTime() % 100000;
        putShop(bearer(reg), update("Gupta Provision Store", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.shopName").value("Gupta Provision Store"))
                .andExpect(jsonPath("$.shopSlug").value(slug))
                .andExpect(jsonPath("$.whatsappPhone").value("9876500000"))
                .andExpect(jsonPath("$.address").value("12 MG Road, Pune"))
                .andExpect(jsonPath("$.defaultLanguage").value("hinglish"));
        mvc.perform(get("/api/shop/me").header("Authorization", bearer(reg)))
                .andExpect(jsonPath("$.shopName").value("Gupta Provision Store"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_logs WHERE event_type = 'SHOP_UPDATED' AND shop_id = ?", Integer.class, shopId)).isEqualTo(1);
        String meta = jdbc.queryForObject("SELECT metadata_json FROM audit_logs WHERE event_type = 'SHOP_UPDATED' AND shop_id = ?", String.class, shopId);
        assertThat(meta).contains("shopName").contains("shopSlug").contains("defaultLanguage");
    }

    @Test
    void cannotTakeAnotherShopsSlugButCanKeepOwn() throws Exception {
        JsonNode a = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        JsonNode b = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String aSlug = a.get("shop").get("shopSlug").asText();
        putShop(bearer(b), update("B Shop", aSlug)).andExpect(status().isConflict());
        putShop(bearer(a), update("A Shop Renamed", aSlug)).andExpect(status().isOk()); // own slug unchanged is fine
    }

    @Test
    void idorIsImpossibleClientCannotChooseWhichShopToEdit() throws Exception {
        JsonNode a = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        JsonNode b = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long aShop = a.get("shop").get("id").asLong();

        // Body-supplied ids are rejected outright (unknown property)...
        var evil = update("Hacked", "hacked-slug-1");
        evil.put("id", aShop);
        putShop(bearer(b), evil).andExpect(status().isBadRequest());
        var evil2 = update("Hacked", "hacked-slug-1");
        evil2.put("shopId", aShop);
        evil2.put("ownerUserId", a.get("user").get("id").asLong());
        putShop(bearer(b), evil2).andExpect(status().isBadRequest());

        // ...and path ids do not exist.
        mvc.perform(get("/api/shop/" + aShop)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/shop/" + aShop).header("Authorization", bearer(b))).andExpect(status().isNotFound());
        mvc.perform(get("/api/shops/" + aShop).header("Authorization", bearer(b))).andExpect(status().isNotFound());

        // B's valid update only ever touches B's shop; A is untouched.
        putShop(bearer(b), update("B Updated", "b-updated-shop")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT shop_name FROM shops WHERE id = ?", String.class, aShop))
                .isEqualTo(a.get("shop").get("shopName").asText());
    }

    @Test
    void putValidation() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        String auth = bearer(reg);

        var badLang = update("Shop One", "shop-one-xyz"); badLang.put("defaultLanguage", "klingon");
        putShop(auth, badLang).andExpect(status().isBadRequest());

        var badSlug = update("Shop One", "Bad Slug!"); putShop(auth, badSlug).andExpect(status().isBadRequest());
        var shortSlug = update("Shop One", "ab"); putShop(auth, shortSlug).andExpect(status().isBadRequest());

        var badWa = update("Shop One", "shop-one-xyz"); badWa.put("whatsappPhone", "12345");
        putShop(auth, badWa).andExpect(status().isBadRequest());

        var blankName = update("   ", "shop-one-xyz"); putShop(auth, blankName).andExpect(status().isBadRequest());

        var longAddr = update("Shop One", "shop-one-xyz"); longAddr.put("address", "x".repeat(300));
        putShop(auth, longAddr).andExpect(status().isBadRequest());

        var ctrl = update("Shop One", "shop-one-xyz"); ctrl.put("address", "line1\nline2");
        putShop(auth, ctrl).andExpect(status().isBadRequest());

        // HTML/SQL metacharacters are stored verbatim as inert text (React renders text nodes; SQL is parameterised)
        var meta = update("<b>Raj's \"Store\"</b>; DROP TABLE shops;--", "raj-store-meta");
        putShop(auth, meta).andExpect(status().isOk())
                .andExpect(jsonPath("$.shopName").value("<b>Raj's \"Store\"</b>; DROP TABLE shops;--"));

        var clearOptional = update("Shop One", "shop-one-xyz"); clearOptional.put("whatsappPhone", null); clearOptional.put("address", "");
        putShop(auth, clearOptional).andExpect(status().isOk()).andExpect(jsonPath("$.whatsappPhone").doesNotExist());
    }

    @Test
    void tokenForDeletedUserIsRejected() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long uid = reg.get("user").get("id").asLong();
        jdbc.update("DELETE FROM shops WHERE owner_user_id = ?", uid);
        jdbc.update("DELETE FROM users WHERE id = ?", uid);
        mvc.perform(get("/api/shop/me").header("Authorization", bearer(reg))).andExpect(status().isUnauthorized());
    }
}
