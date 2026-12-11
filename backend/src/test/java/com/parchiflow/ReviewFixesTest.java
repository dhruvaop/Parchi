package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.parchiflow.parchi.ParchiDtos.ParchiLineDto;
import com.parchiflow.parchi.ShareText;
import com.parchiflow.share.WhatsAppLink;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Review Agent must-fix items 2 (udhaar balances beyond 1,000 rows) and 3 (share-text footer preservation). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ReviewFixesTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void thirtyFiveLineParchiKeepsTotalAndMoreSummaryWithin1500Chars() {
        List<ParchiLineDto> lines = new ArrayList<>();
        for (int i = 1; i <= 35; i++) {
            lines.add(new ParchiLineDto(i, (long) i, "आटा गेहूं का आटा नंबर " + i + " बासमती चावल", null, "WEIGHT",
                    new BigDecimal("1.250"), "KG", new BigDecimal("1.275"), "KG", new BigDecimal("45.50"), "KG",
                    new BigDecimal("56.88"), new BigDecimal("58.01"), "FULFILLED", null, null));
        }
        String text = ShareText.forParchi("Sharma Kirana Store", 42, "Asha", "FINALIZED", lines,
                new BigDecimal("1990.63"), new BigDecimal("2030.35"), new BigDecimal("-0.35"), new BigDecimal("2030.00"));
        assertThat(text.length()).isLessThanOrEqualTo(1500);
        assertThat(text).contains("Total: ₹2030.00").contains("Subtotal: ₹2030.35").contains("… +");
        assertThat(text).endsWith("- ParchiFlow");
        assertThat(Character.isHighSurrogate(text.charAt(text.length() - 1))).isFalse();
        String url = WhatsAppLink.build("9876543210", text);
        String enc = url.substring(url.indexOf("text=") + 5);
        assertThat(URLDecoder.decode(enc, StandardCharsets.UTF_8)).isEqualTo(text);
        assertThat(URLDecoder.decode(enc, StandardCharsets.UTF_8)).contains("Total: ₹2030.00");
        // short parchis are unchanged (no "more" marker)
        String small = ShareText.forParchi("S", 1, "A", "ESTIMATED", lines.subList(0, 3), new BigDecimal("170.63"), null, null, null);
        assertThat(small).doesNotContain("… +").contains("Estimate: ₹170.63").contains("3. ");
    }

    @Test
    void udhaarBalancesStayAccurateBeyond1000Rows() throws Exception {
        JsonNode reg = TestData.register(mvc, TestData.registerBody(TestData.phone()));
        long shopId = reg.get("shop").get("id").asLong();
        Timestamp now = Timestamp.from(Instant.now());
        // Customer "old" only has rows older than the 1,000 most recent rows of the shop.
        jdbc.update("INSERT INTO udhaar_records (shop_id, customer_ref, customer_name, customer_phone, entry_type, amount, balance_after, status, created_at) "
                + "VALUES (?, 'cust_old', 'Old Customer', '9876500001', 'DEBIT', 500.00, 500.00, 'OPEN', ?)", shopId, now);
        // 60 busy customers x 20 rows = 1,200 newer rows; each ends with balance 10.00 (debit 30, credit 20).
        for (int c = 0; c < 60; c++) {
            String ref = "cust_busy" + c;
            for (int r = 0; r < 20; r++) {
                boolean debit = r % 2 == 0;
                BigDecimal bal = debit ? new BigDecimal("30.00") : new BigDecimal("10.00");
                jdbc.update("INSERT INTO udhaar_records (shop_id, customer_ref, customer_name, entry_type, amount, balance_after, status, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, 'OPEN', ?)", shopId, ref, "Busy " + c, debit ? "DEBIT" : "CREDIT",
                        debit ? new BigDecimal("30.00") : new BigDecimal("20.00"), bal, now);
            }
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ?", Integer.class, shopId)).isEqualTo(1201);

        String body = mvc.perform(get("/api/udhaar").header("Authorization", TestData.bearer(reg)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        JsonNode ledger = TestData.JSON.readTree(body);
        assertThat(ledger.get("customers")).hasSize(61);
        JsonNode old = null;
        for (JsonNode c : ledger.get("customers")) if (c.get("customerRef").asText().equals("cust_old")) old = c;
        assertThat(old).as("customer whose latest row is older than 1,000 rows is still listed").isNotNull();
        assertThat(new BigDecimal(old.get("balance").asText())).isEqualByComparingTo("500.00");
        assertThat(old.get("customerName").asText()).isEqualTo("Old Customer");
        assertThat(old.get("customerPhone").asText()).isEqualTo("9876500001");
        assertThat(new BigDecimal(ledger.get("totalOutstanding").asText())).isEqualByComparingTo("1100.00"); // 500 + 60 x 10
        assertThat(ledger.get("entries").size()).isLessThanOrEqualTo(200);
    }
}
