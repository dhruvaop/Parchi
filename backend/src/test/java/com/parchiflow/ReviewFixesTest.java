package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** The udhaar table stays in the database. The ledger API is not part of Phase 1. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReviewFixesTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void udhaarTableRemainsButTheLedgerApiIsGone() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long shopId = reg.get("shop").get("id").asLong();
        jdbc.update("INSERT INTO udhaar_records (shop_id, customer_ref, customer_name, customer_phone, entry_type, amount, balance_after, status, created_at) "
                + "VALUES (?, 'cust_old', 'Old Customer', '9876500001', 'DEBIT', 500.00, 500.00, 'OPEN', ?)", shopId, Timestamp.from(Instant.now()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ?", Integer.class, shopId)).isEqualTo(1);
        mvc.perform(get("/api/udhaar").header("Authorization", TestData.bearer(reg))).andExpect(status().isNotFound());
        mvc.perform(post("/api/udhaar").header("Authorization", TestData.bearer(reg))
                .contentType("application/json").content("{\"amount\":1}")).andExpect(status().isNotFound());
    }
}
