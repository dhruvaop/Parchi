package com.parchiflow;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Cancel, delete, and a second finalize after FINALIZED are 409 and leave the row locked. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ParchiLockIntegrationTest {
    @Autowired MockMvc mvc;

    @Test
    void cancelDeleteAndRefinalizeAfterFinalizedAre409() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long rice = TestData.item(mvc, reg, "Lock Rice", "KG", "40.00").get("id").asLong();
        String slug = reg.get("shop").get("shopSlug").asText();
        String created = mvc.perform(post("/api/public/shops/" + slug + "/parchis").contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(TestData.parchi(TestData.line(rice, "WEIGHT", "1", "KG", "one")))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = TestData.JSON.readTree(created).get("parchiId").asLong();
        String auth = TestData.bearer(reg);

        mvc.perform(put("/api/parchis/" + id + "/reconcile").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of("version", 0, "finalize", true))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED"));

        mvc.perform(post("/api/parchis/" + id + "/cancel").header("Authorization", auth)).andExpect(status().isConflict());
        mvc.perform(delete("/api/parchis/" + id).header("Authorization", auth)).andExpect(status().isConflict());
        mvc.perform(put("/api/parchis/" + id + "/reconcile").header("Authorization", auth).contentType(MediaType.APPLICATION_JSON)
                        .content(TestData.JSON.writeValueAsString(Map.of("version", 1, "finalize", true))))
                .andExpect(status().isConflict());

        mvc.perform(get("/api/parchis/" + id).header("Authorization", auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FINALIZED"));
    }
}
