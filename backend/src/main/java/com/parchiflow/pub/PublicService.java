package com.parchiflow.pub;

import com.parchiflow.audit.AuditService;
import com.parchiflow.auth.Identifiers;
import com.parchiflow.pub.PublicDtos.CreateGuestParchiRequest;
import com.parchiflow.pub.PublicDtos.GuestLine;
import com.parchiflow.pub.PublicDtos.GuestLineRequest;
import com.parchiflow.pub.PublicDtos.GuestParchiCreated;
import com.parchiflow.pub.PublicDtos.GuestParchiView;
import com.parchiflow.pub.PublicDtos.PublicItem;
import com.parchiflow.pub.PublicDtos.PublicShop;
import com.parchiflow.parchi.ParchiRefs;
import com.parchiflow.ratecard.RateCardDtos.RateCardItemDto;
import com.parchiflow.ratecard.RateCardService;
import com.parchiflow.shop.Slugs;
import com.parchiflow.util.Hashes;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PublicService {

    static final BigDecimal MAX_SUBTOTAL = new BigDecimal("99999999.99"); // DECIMAL(10,2)
    private static final SecureRandom RNG = new SecureRandom();
    // Dummy so a missing parchi costs the same compare as a real one.
    private static final String DUMMY_HASH = "0".repeat(64);

    private record ShopRow(long id, String slug, String name, String whatsapp, String address, String roundOff, String lang, String upiId) {}

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public PublicService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    // ------------------------------------------------------------------ shop lookup

    public PublicShop shop(String slug) {
        ShopRow s = findShop(slug);
        List<PublicItem> items = jdbc.query("SELECT " + RateCardService.COLS + " FROM rate_card_items WHERE shop_id = ? AND active = TRUE ORDER BY canonical_name",
                RateCardService.MAPPER_ROW, s.id()).stream()
                .map(i -> new PublicItem(i.id(), i.canonicalName(), i.aliases(), i.baseUnit(), i.ratePerBaseUnit(), i.isLoose(), i.inStock()))
                .toList();
        return new PublicShop(s.slug(), s.name(), s.whatsapp() == null ? null : "91" + s.whatsapp(), s.address(), s.upiId(), s.roundOff(), s.lang(), items);
    }

    public long shopId(String slug) {
        return findShop(slug).id();
    }

    private ShopRow findShop(String slug) {
        String norm = slug == null ? "" : slug.toLowerCase(Locale.ROOT);
        if (!Slugs.VALID.matcher(norm).matches()) {
            throw shopNotFound();
        }
        List<ShopRow> rows = jdbc.query("SELECT id, shop_slug, shop_name, whatsapp_number, address, round_off_mode, default_language, upi_id FROM shops WHERE shop_slug = ?",
                (rs, i) -> new ShopRow(rs.getLong("id"), rs.getString("shop_slug"), rs.getString("shop_name"), rs.getString("whatsapp_number"),
                        rs.getString("address"), rs.getString("round_off_mode"), rs.getString("default_language"), rs.getString("upi_id")), norm);
        if (rows.isEmpty()) {
            throw shopNotFound();
        }
        return rows.get(0);
    }

    private static ApiException shopNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Shop not found");
    }

    // ------------------------------------------------------------------ submit

    @Transactional
    public GuestParchiCreated submit(String slug, CreateGuestParchiRequest r, String ip, Long customerUserId) {
        return create(findShop(slug), r, ip, true, customerUserId);
    }

    /** Shopkeeper walk-in / quick-bill parchi: origin SHOP, no guest token. */
    @Transactional
    public GuestParchiCreated submitForShop(long shopId, CreateGuestParchiRequest r, String ip) {
        ShopRow shop = jdbc.queryForObject("SELECT id, shop_slug, shop_name, whatsapp_number, address, round_off_mode, default_language, upi_id FROM shops WHERE id = ?",
                (rs, i) -> new ShopRow(rs.getLong("id"), rs.getString("shop_slug"), rs.getString("shop_name"), rs.getString("whatsapp_number"),
                        rs.getString("address"), rs.getString("round_off_mode"), rs.getString("default_language"), rs.getString("upi_id")), shopId);
        return create(shop, r, ip, false, null);
    }

    private GuestParchiCreated create(ShopRow shop, CreateGuestParchiRequest r, String ip, boolean guest, Long customerUserId) {
        String phone = Identifiers.phoneOrNull(r.customerPhone(), "customerPhone");
        String name = r.customerName().trim();
        if (name.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "customerName: must not be blank");
        }
        String rawText = r.rawParchiText() == null || r.rawParchiText().isBlank() ? null : r.rawParchiText().trim();
        if (rawText != null) {
            for (int i = 0; i < rawText.length(); i++) {
                char c = rawText.charAt(i);
                if (Character.isISOControl(c) && c != '\n' && c != '\r' && c != '\t') {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "rawParchiText: must not contain control characters");
                }
            }
        }

        // Active items of THIS shop only: client-supplied ids from other shops simply do not match.
        Map<Long, RateCardItemDto> items = new HashMap<>();
        jdbc.query("SELECT " + RateCardService.COLS + " FROM rate_card_items WHERE shop_id = ? AND active = TRUE",
                RateCardService.MAPPER_ROW, shop.id()).forEach(i -> items.put(i.id(), i));

        List<GuestLineRequest> submitted = r.submittedLines();
        if (submitted.isEmpty() || submitted.size() > 50) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines: provide 1 to 50 lines");
        }
        List<Priced> priced = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        boolean anyMissing = false;
        for (GuestLineRequest l : submitted) {
            Priced p = price(l, items);
            priced.add(p);
            if (p.total != null) {
                subtotal = subtotal.add(p.total);
            }
            anyMissing |= p.lineStatus.equals("MISSING_RATE");
            if (p.lineStatus.equals("OUT_OF_STOCK")) {
                warnings.add("An item is out of stock: " + p.canonicalName);
            }
        }
        long missing = priced.stream().filter(p -> p.lineStatus.equals("MISSING_RATE")).count();
        if (missing > 0) {
            warnings.add(missing + " item(s) have no rate on the shop's rate card; the shop will quote the price");
        }
        if (subtotal.compareTo(MAX_SUBTOTAL) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines: estimate is too large");
        }
        subtotal = Pricing.money(subtotal);

        String contentHash = contentHash(shop.id(), phone, priced);

        String token = null;
        String tokenHash = null;
        if (guest) {
            byte[] raw = new byte[32];
            RNG.nextBytes(raw);                                       // 256-bit CSPRNG token
            token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
            tokenHash = Hashes.sha256Hex(token);                      // only the hash is stored; the token is never logged
        }

        String status = anyMissing ? "DRAFT" : "ESTIMATED";
        Long linked = guest ? customerUserId : null;
        // payment_status is NOT NULL, so the retained column is still written. It is not returned.
        // Postgres holds pg_advisory_xact_lock for this shop, so parallel submits cannot take the
        // same number. H2 has no advisory locks and allows another statement after a unique
        // violation, so a collision there retries in this transaction.
        long orderId = 0;
        String parchiRef = null;
        for (int attempt = 0; attempt < 8; attempt++) {
            parchiRef = ParchiRefs.allocate(jdbc, shop.id());
            try {
                orderId = insertReturningId(
                        "INSERT INTO parchi_orders (shop_id, customer_user_id, customer_name, customer_phone, raw_parchi_text, content_hash, guest_token_hash, "
                                + "origin, status, payment_status, estimated_subtotal, version, parchi_ref) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'UNPAID', ?, 0, ?)",
                        shop.id(), linked, name, phone, rawText, contentHash, tokenHash, guest ? "PUBLIC" : "SHOP", status, subtotal, parchiRef);
                break;
            } catch (DataIntegrityViolationException ex) {
                if (attempt == 7 || !ParchiRefs.isRefCollision(ex)) throw ex;
            }
        }

        List<Long> lineIds = insertLines(orderId, priced);
        List<GuestLine> out = new ArrayList<>();
        for (int i = 0; i < priced.size(); i++) {
            Priced p = priced.get(i);
            out.add(new GuestLine(lineIds.get(i), p.itemId, p.canonicalName, p.raw, p.type, p.qty, p.unit, p.snapshot, p.total, p.lineStatus, null, null));
        }
        OffsetDateTime createdAt = jdbc.queryForObject("SELECT created_at FROM parchi_orders WHERE id = ?", OffsetDateTime.class, orderId);

        audit.log(AuditService.PARCHI_SUBMITTED, null, shop.id(), ip, Map.of("parchiId", orderId, "lines", priced.size(), "status", status,
                "origin", guest ? "PUBLIC" : "SHOP"));
        return new GuestParchiCreated(orderId, orderId, token, status, subtotal, subtotal, warnings, out, createdAt, parchiRef);
    }

    private record Priced(Long itemId, String canonicalName, String raw, String type, BigDecimal qty, String unit,
                          BigDecimal snapshot, BigDecimal total, String lineStatus, String rateUnit) {
        Priced(Long itemId, String canonicalName, String raw, String type, BigDecimal qty, String unit,
               BigDecimal snapshot, BigDecimal total, String lineStatus) {
            this(itemId, canonicalName, raw, type, qty, unit, snapshot, total, lineStatus, null);
        }
    }

    private Priced price(GuestLineRequest l, Map<Long, RateCardItemDto> items) {
        String type = l.requestedType().trim().toUpperCase(Locale.ROOT);
        if (!Pricing.TYPES.contains(type)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines.requestedType: must be WEIGHT, VOLUME, COUNT or AMOUNT_INR");
        }
        if (l.quantity() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines.requestedQty: required");
        }
        BigDecimal qty = Pricing.qty(l.quantity());
        String raw = l.rawLineText() == null || l.rawLineText().isBlank() ? null : l.rawLineText().trim();
        RateCardItemDto item = l.rateCardItemId() == null ? null : items.get(l.rateCardItemId());
        String unit = l.requestedUnit() == null || l.requestedUnit().isBlank()
                ? (type.equals("AMOUNT_INR") ? "INR" : (item == null ? null : item.baseUnit()))
                : l.requestedUnit().trim().toUpperCase(Locale.ROOT);
        if (unit == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines.requestedUnit: required");
        }
        if (!Pricing.unitMatchesType(type, unit)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines.requestedUnit: " + unit + " is not valid for " + type);
        }

        if (type.equals("AMOUNT_INR")) {
            BigDecimal amount = Pricing.money(qty);
            if (item == null) {
                return new Priced(null, null, raw, type, qty, unit, null, amount, "MISSING_RATE");
            }
            return new Priced(item.id(), item.canonicalName(), raw, type, qty, unit, item.ratePerBaseUnit(), amount,
                    item.inStock() ? "MATCHED" : "OUT_OF_STOCK", item.baseUnit());
        }
        if (item == null) { // unknown / inactive / other-shop id, or a free-text note line
            return new Priced(null, null, raw, type, qty, unit, null, null, "MISSING_RATE");
        }
        BigDecimal total = Pricing.quantityLineTotal(type, qty, unit, item.baseUnit(), item.ratePerBaseUnit());
        if (!item.inStock()) { // keep the snapshot for the shopkeeper but do not charge for it in the estimate
            return new Priced(item.id(), item.canonicalName(), raw, type, qty, unit, item.ratePerBaseUnit(), null, "OUT_OF_STOCK", item.baseUnit());
        }
        return new Priced(item.id(), item.canonicalName(), raw, type, qty, unit, item.ratePerBaseUnit(), total, "MATCHED", item.baseUnit());
    }

    private String contentHash(long shopId, String phone, List<Priced> lines) {
        List<String> parts = new ArrayList<>();
        for (Priced p : lines) {
            parts.add((p.itemId == null ? "-" : p.itemId) + "|" + p.type + "|" + p.qty.toPlainString() + "|" + p.unit + "|"
                    + (p.raw == null ? "" : p.raw.toLowerCase(Locale.ROOT)));
        }
        java.util.Collections.sort(parts);
        return Hashes.sha256Hex(shopId + "\n" + (phone == null ? "" : phone) + "\n" + String.join("\n", parts));
    }

    // ------------------------------------------------------------------ guest read

    /** Uniform 404 for unknown id, missing token and wrong token. Constant-time hash comparison. */
    public GuestParchiView readInShop(String slug, long id, String token) {
        GuestParchiView view = read(id, token);
        String norm = slug == null ? "" : slug.toLowerCase(Locale.ROOT);
        if (!view.shopSlug().equals(norm)) throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
        return view;
    }

    public GuestParchiView read(long id, String token) {
        record Row(String hash, long shopId, String customerName, String status, BigDecimal est, BigDecimal fin, OffsetDateTime at, String parchiRef) {}
        RowMapper<Row> m = (rs, i) -> new Row(rs.getString("guest_token_hash"), rs.getLong("shop_id"), rs.getString("customer_name"),
                rs.getString("status"), rs.getBigDecimal("estimated_subtotal"),
                rs.getBigDecimal("final_payable"), rs.getObject("created_at", OffsetDateTime.class), rs.getString("parchi_ref"));
        List<Row> rows = jdbc.query("SELECT guest_token_hash, shop_id, customer_name, status, estimated_subtotal, final_payable, created_at, parchi_ref "
                + "FROM parchi_orders WHERE id = ? AND deleted_at IS NULL", m, id);
        Row row = rows.isEmpty() ? null : rows.get(0);

        String presented = token == null || token.isBlank() || token.length() > 128 ? "" : Hashes.sha256Hex(token);
        String stored = row == null || row.hash() == null ? DUMMY_HASH : row.hash();
        boolean ok = MessageDigest.isEqual(presented.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
        if (row == null || !ok || presented.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
        }
        String[] shop = jdbc.queryForObject("SELECT shop_name, shop_slug, upi_id FROM shops WHERE id = ?",
                (rs, i) -> new String[] {rs.getString(1), rs.getString(2), rs.getString(3)}, row.shopId());
        List<GuestLine> lines = jdbc.query(
                "SELECT l.id, l.rate_card_item_id, i.canonical_name, l.raw_line_text, l.requested_type, l.requested_qty, l.requested_unit, "
                        + "l.unit_rate_snapshot, l.estimated_line_total, l.line_status, l.actual_qty, l.actual_line_total FROM parchi_lines l "
                        + "LEFT JOIN rate_card_items i ON i.id = l.rate_card_item_id WHERE l.parchi_order_id = ? ORDER BY l.id",
                (rs, i) -> new GuestLine(rs.getLong("id"), (Long) rs.getObject("rate_card_item_id"), rs.getString("canonical_name"),
                        rs.getString("raw_line_text"), rs.getString("requested_type"), rs.getBigDecimal("requested_qty"),
                        rs.getString("requested_unit"), rs.getBigDecimal("unit_rate_snapshot"), rs.getBigDecimal("estimated_line_total"),
                        rs.getString("line_status"), rs.getBigDecimal("actual_qty"), rs.getBigDecimal("actual_line_total")), id);
        return new GuestParchiView(id, shop[0], shop[1], shop[2], row.customerName(), row.status(), row.est(), row.fin(), lines, row.at(), row.parchiRef());
    }

    /**
     * One batched INSERT. Do not read generated keys: with {@code reWriteBatchedInserts} they are not guaranteed
     * to come back in input order. Identity values for this order are assigned in insert order, so {@code ORDER BY id}
     * is the line order.
     */
    private List<Long> insertLines(long orderId, List<Priced> priced) {
        if (priced.isEmpty()) return List.of();
        final String sql = "INSERT INTO parchi_lines (parchi_order_id, rate_card_item_id, raw_line_text, requested_type, requested_qty, requested_unit, "
                + "unit_rate_snapshot, rate_unit_snapshot, estimated_line_total, line_status) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        jdbc.batchUpdate(sql, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override public void setValues(PreparedStatement ps, int i) throws java.sql.SQLException {
                Priced p = priced.get(i);
                Object[] a = {orderId, p.itemId, p.raw, p.type, p.qty, p.unit, p.snapshot, p.snapshot == null ? null : p.rateUnit, p.total, p.lineStatus};
                for (int k = 0; k < a.length; k++) ps.setObject(k + 1, a[k]);
            }
            @Override public int getBatchSize() { return priced.size(); }
        });
        List<Long> ids = jdbc.queryForList("SELECT id FROM parchi_lines WHERE parchi_order_id = ? ORDER BY id", Long.class, orderId);
        if (ids.size() != priced.size()) {
            throw new IllegalStateException("parchi line id count " + ids.size() + " != line count " + priced.size());
        }
        return ids;
    }

    private long insertReturningId(String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, new String[] {"id"});
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) {
            throw new IllegalStateException("No generated key");
        }
        return key.longValue();
    }
}
