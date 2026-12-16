package com.parchiflow.ratecard;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.parchiflow.audit.AuditService;
import com.parchiflow.ratecard.RateCardDtos.RateCardItemDto;
import com.parchiflow.ratecard.RateCardDtos.RateCardItemRequest;
import com.parchiflow.security.AuthUser;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Every statement is scoped by the shop_id of the authenticated DB principal ("WHERE id = ? AND shop_id = ?").
 * A foreign or unknown id is indistinguishable: 404.
 */
@Service
public class RateCardService {

    public static final Set<String> UNITS = Set.of("KG", "G", "L", "ML", "PCS", "PKT");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

    public static final String COLS = "id, canonical_name, aliases_json, base_unit, rate_per_base_unit, is_loose, in_stock, active, updated_at";

    public static final RowMapper<RateCardItemDto> MAPPER_ROW = (rs, i) -> new RateCardItemDto(
            rs.getLong("id"), rs.getString("canonical_name"), parseAliases(rs.getString("aliases_json")),
            rs.getString("base_unit"), rs.getBigDecimal("rate_per_base_unit").setScale(2, RoundingMode.HALF_UP),
            rs.getBoolean("is_loose"), rs.getBoolean("in_stock"), rs.getBoolean("active"),
            rs.getObject("updated_at", OffsetDateTime.class));

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public RateCardService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public static List<String> parseAliases(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return MAPPER.readValue(json, STRINGS);
        } catch (JsonProcessingException e) {
            return List.of();
        }
    }

    /** @param active "true" (default) | "false" | "all" */
    public List<RateCardItemDto> list(AuthUser me, String active, Boolean inStock, String q) {
        StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM rate_card_items WHERE shop_id = ?");
        List<Object> args = new ArrayList<>(List.of(me.shopId()));
        String a = active == null ? "true" : active.toLowerCase(Locale.ROOT);
        switch (a) {
            case "true" -> sql.append(" AND active = TRUE");
            case "false" -> sql.append(" AND active = FALSE");
            case "all" -> { }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "active: must be true, false or all");
        }
        if (inStock != null) {
            sql.append(" AND in_stock = ?");
            args.add(inStock);
        }
        sql.append(" ORDER BY canonical_name");
        List<RateCardItemDto> items = jdbc.query(sql.toString(), MAPPER_ROW, args.toArray());
        if (q != null && !q.isBlank()) { // in-memory filter: no LIKE / no SQL built from user text
            if (q.trim().length() > 80) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "q: too long");
            }
            // NFC + ZWJ/ZWNJ stripped on both sides, so an NFC query matches an alias stored as NFD.
            String needle = fold(q);
            if (!needle.isEmpty()) {
                items = items.stream().filter(it -> fold(it.canonicalName()).contains(needle)
                        || it.aliases().stream().anyMatch(al -> fold(al).contains(needle))).toList();
            }
        }
        return items;
    }

    @Transactional
    public RateCardItemDto create(AuthUser me, RateCardItemRequest r, String ip) {
        String name = r.canonicalName().trim();
        String unit = unit(r.baseUnit());
        String aliases = aliasesJson(r.aliases());
        if (name.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "canonicalName: must not be blank");
        }
        if (nameTaken(me.shopId(), name, null)) {
            throw new ApiException(HttpStatus.CONFLICT, "An item with this name already exists");
        }
        BigDecimal rate = r.ratePerBaseUnit().setScale(2, RoundingMode.HALF_UP);
        jdbc.update("INSERT INTO rate_card_items (shop_id, canonical_name, aliases_json, base_unit, rate_per_base_unit, is_loose, in_stock, active) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, TRUE)",
                me.shopId(), name, aliases, unit, rate, r.isLoose() == null || r.isLoose(), r.inStock() == null || r.inStock());
        Long id = jdbc.queryForObject("SELECT id FROM rate_card_items WHERE shop_id = ? AND canonical_name = ?", Long.class, me.shopId(), name);
        appendHistory(id, null, rate, me.userId(), r.reason());
        audit.log(AuditService.RATE_ITEM_CREATED, me.userId(), me.shopId(), ip, Map.of("itemId", id));
        return get(me, id);
    }

    @Transactional
    public RateCardItemDto update(AuthUser me, long id, RateCardItemRequest r, String ip) {
        RateCardItemDto before = get(me, id); // 404 if not in caller's shop
        String name = r.canonicalName().trim();
        String unit = unit(r.baseUnit());
        String aliases = aliasesJson(r.aliases());
        if (name.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "canonicalName: must not be blank");
        }
        if (nameTaken(me.shopId(), name, id)) {
            throw new ApiException(HttpStatus.CONFLICT, "An item with this name already exists");
        }
        BigDecimal rate = r.ratePerBaseUnit().setScale(2, RoundingMode.HALF_UP);
        boolean isLoose = r.isLoose() == null ? before.isLoose() : r.isLoose();
        boolean inStock = r.inStock() == null ? before.inStock() : r.inStock();
        boolean active = r.active() == null ? before.active() : r.active();

        int n = jdbc.update("UPDATE rate_card_items SET canonical_name = ?, aliases_json = ?, base_unit = ?, rate_per_base_unit = ?, "
                        + "is_loose = ?, in_stock = ?, active = ?, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND shop_id = ?",
                name, aliases, unit, rate, isLoose, inStock, active, id, me.shopId());
        if (n == 0) {
            throw notFound();
        }
        boolean rateChanged = rate.compareTo(before.ratePerBaseUnit()) != 0;
        if (rateChanged) {
            appendHistory(id, before.ratePerBaseUnit(), rate, me.userId(), r.reason());
        }
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("itemId", id);
        meta.put("rateChanged", rateChanged);
        meta.put("activeChanged", active != before.active());
        audit.log(AuditService.RATE_ITEM_UPDATED, me.userId(), me.shopId(), ip, meta);
        return get(me, id);
    }

    /** Partial update used by PATCH. Name, unit and stock stay as stored. */
    @Transactional
    public RateCardItemDto patchRate(AuthUser me, long id, RateCardDtos.RatePatchRequest patch, String ip) {
        RateCardItemDto before = get(me, id);
        return update(me, id, new RateCardItemRequest(before.canonicalName(), before.aliases(), before.baseUnit(),
                patch.ratePerBaseUnit(), before.isLoose(), before.inStock(), before.active(), patch.reason()), ip);
    }

    @Transactional
    public void softDelete(AuthUser me, long id, String ip) {
        int n = jdbc.update("UPDATE rate_card_items SET active = FALSE, updated_at = CURRENT_TIMESTAMP WHERE id = ? AND shop_id = ?", id, me.shopId());
        if (n == 0) {
            throw notFound();
        }
        audit.log(AuditService.RATE_ITEM_DELETED, me.userId(), me.shopId(), ip, Map.of("itemId", id));
    }

    public RateCardItemDto get(AuthUser me, long id) {
        List<RateCardItemDto> rows = jdbc.query("SELECT " + COLS + " FROM rate_card_items WHERE id = ? AND shop_id = ?", MAPPER_ROW, id, me.shopId());
        if (rows.isEmpty()) {
            throw notFound();
        }
        return rows.get(0);
    }

    // ------------------------------------------------------------------ helpers

    public List<RateCardDtos.RateHistoryEntry> history(AuthUser me, long id) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM rate_card_items WHERE id = ? AND shop_id = ?", Integer.class, id, me.shopId());
        if (n == null || n == 0) throw notFound();
        return jdbc.query("SELECT old_rate, new_rate, changed_at, reason FROM rate_history WHERE rate_card_item_id = ? ORDER BY id",
                (rs, i) -> new RateCardDtos.RateHistoryEntry(rs.getBigDecimal("old_rate"), rs.getBigDecimal("new_rate"),
                        rs.getObject("changed_at", java.time.OffsetDateTime.class), rs.getString("reason")), id);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Rate card item not found");
    }

    private boolean nameTaken(long shopId, String name, Long exceptId) {
        Integer n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM rate_card_items WHERE shop_id = ? AND LOWER(canonical_name) = LOWER(?) AND id <> ?",
                Integer.class, shopId, name, exceptId == null ? -1L : exceptId);
        return n != null && n > 0;
    }

    private void appendHistory(long itemId, BigDecimal oldRate, BigDecimal newRate, long userId, String reason) {
        String why = reason == null || reason.isBlank() ? null : reason.trim();
        jdbc.update("INSERT INTO rate_history (rate_card_item_id, old_rate, new_rate, changed_by, reason) VALUES (?, ?, ?, ?, ?)",
                itemId, oldRate, newRate, userId, why);
    }

    private static String unit(String raw) {
        String u = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!UNITS.contains(u)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "baseUnit: must be one of KG, G, L, ML, PCS, PKT");
        }
        return u;
    }

    private static String aliasesJson(List<String> aliases) {
        if (aliases == null || aliases.isEmpty()) {
            return "[]";
        }
        List<String> clean = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String a : aliases) {
            String t = storedAlias(a);
            if (!t.isEmpty() && seen.add(fold(t))) {
                clean.add(t);
            }
        }
        try {
            String json = MAPPER.writeValueAsString(clean);
            if (json.length() > 1000) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "aliases: too long (max 1000 characters in total)");
            }
            return json;
        } catch (JsonProcessingException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "aliases: invalid");
        }
    }

    /** Display form stored on write: NFC, with ZWJ and ZWNJ removed. Case is kept. */
    static String storedAlias(String raw) {
        if (raw == null) return "";
        String stripped = raw.replace("\u200C", "").replace("\u200D", "").trim();
        return Normalizer.normalize(stripped, Normalizer.Form.NFC);
    }

    /** Comparison form: the stored form, lowercased. */
    static String fold(String raw) {
        return storedAlias(raw).toLowerCase(Locale.ROOT);
    }
}
