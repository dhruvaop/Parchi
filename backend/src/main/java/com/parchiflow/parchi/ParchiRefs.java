package com.parchiflow.parchi;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

/** Human slip numbers, unique per shop: PF-YYYYMMDD-NNN in Asia/Kolkata. */
public final class ParchiRefs {
    public static final ZoneId ZONE = ZoneId.of("Asia/Kolkata");

    private ParchiRefs() {}

    /**
     * Next number for this shop. On Postgres the shop is locked for the rest of the transaction
     * with {@code pg_advisory_xact_lock(shop_id)}, so parallel submits cannot take the same number.
     * H2 has no advisory locks; the insert retries if the unique index rejects a duplicate.
     */
    public static String allocate(JdbcTemplate jdbc, long shopId) {
        lockShop(jdbc, shopId);
        String prefix = "PF-" + LocalDate.now(ZONE).format(DateTimeFormatter.BASIC_ISO_DATE) + "-";
        Integer max = jdbc.queryForObject(
                "SELECT COALESCE(MAX(CAST(SUBSTRING(parchi_ref FROM 13) AS INT)), 0) FROM parchi_orders WHERE shop_id = ? AND parchi_ref LIKE ?",
                Integer.class, shopId, prefix + "%");
        return prefix + String.format("%03d", (max == null ? 0 : max) + 1);
    }

    public static boolean isRefCollision(DataIntegrityViolationException ex) {
        String message = ex.getMostSpecificCause().getMessage();
        if (message == null) return false;
        String lower = message.toLowerCase(Locale.ROOT);
        return lower.contains("parchi_ref") || lower.contains("ux_po_shop_ref");
    }

    private static void lockShop(JdbcTemplate jdbc, long shopId) {
        boolean postgres;
        try {
            String product = jdbc.execute((ConnectionCallback<String>) con -> con.getMetaData().getDatabaseProductName());
            postgres = product != null && product.toLowerCase(Locale.ROOT).contains("postgresql");
        } catch (DataAccessException ex) {
            return;
        }
        if (!postgres) return;
        // pg_advisory_xact_lock returns void. The Postgres JDBC driver cannot read that as a
        // number ("Bad value for type long"), and Spring reports the conversion as a conflict.
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> { }, shopId);
    }
}
