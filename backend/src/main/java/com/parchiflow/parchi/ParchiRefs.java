package com.parchiflow.parchi;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Human slip numbers, unique per shop: PF-YYYYMMDD-NNN in Asia/Kolkata. */
public final class ParchiRefs {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private ParchiRefs() {}

    public static String allocate(JdbcTemplate jdbc, long shopId) {
        String prefix = "PF-" + LocalDate.now(ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "-";
        for (int attempt = 0; attempt < 5; attempt++) {
            Integer max = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(CAST(SUBSTRING(parchi_ref FROM 13) AS INT)), 0) FROM parchi_orders WHERE shop_id = ? AND parchi_ref LIKE ?",
                    Integer.class, shopId, prefix + "%");
            String ref = prefix + String.format("%03d", (max == null ? 0 : max) + 1);
            Integer taken = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM parchi_orders WHERE shop_id = ? AND parchi_ref = ?", Integer.class, shopId, ref);
            if (taken == null || taken == 0) return ref;
        }
        throw new DataIntegrityViolationException("Could not allocate a parchi ref");
    }
}
