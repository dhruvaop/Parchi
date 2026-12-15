package com.parchiflow.udhaar;

import com.parchiflow.audit.AuditService;
import com.parchiflow.auth.Identifiers;
import com.parchiflow.security.AuthUser;
import com.parchiflow.share.WhatsAppLink;
import com.parchiflow.udhaar.UdhaarDtos.CreateUdhaarRequest;
import com.parchiflow.udhaar.UdhaarDtos.CustomerBalance;
import com.parchiflow.udhaar.UdhaarDtos.SettleUdhaarRequest;
import com.parchiflow.udhaar.UdhaarDtos.UdhaarEntry;
import com.parchiflow.udhaar.UdhaarDtos.UdhaarLedger;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.sql.PreparedStatement;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Append-only udhaar ledger: this service only INSERTs udhaar_records (never UPDATE/DELETE). balance_after is computed server-side
 * from the latest row for (shop_id, customer_ref) while holding a per-shop row lock.
 */
@Service
public class UdhaarService {
    private static final SecureRandom RNG = new SecureRandom();
    private static final RowMapper<UdhaarEntry> MAPPER = (rs, i) -> new UdhaarEntry(rs.getLong("id"), rs.getString("customer_ref"),
            rs.getString("customer_name"), rs.getString("customer_phone"), (Long) rs.getObject("parchi_order_id"), rs.getString("entry_type"),
            rs.getBigDecimal("amount"), rs.getBigDecimal("balance_after"), rs.getObject("due_date", LocalDate.class), rs.getString("status"),
            rs.getString("note"), rs.getObject("created_at", OffsetDateTime.class));

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public UdhaarService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public UdhaarLedger ledger(AuthUser me, String customerRef, String status) {
        long shopId = me.shopId();
        // Per-customer CURRENT balance = that customer's latest row, computed over ALL rows of the shop (no row cap),
        // so shops with more than 1,000 ledger rows still get exact balances and totalOutstanding.
        List<UdhaarEntry> latest = jdbc.query("SELECT * FROM udhaar_records WHERE shop_id = ? AND id IN "
                        + "(SELECT MAX(id) FROM udhaar_records WHERE shop_id = ? GROUP BY customer_ref) ORDER BY id DESC",
                MAPPER, shopId, shopId);
        // Most recent non-null name/phone per customer (a later settlement row may omit them).
        Map<String, String> names = new HashMap<>();
        jdbc.query("SELECT u.customer_ref, u.customer_name FROM udhaar_records u JOIN (SELECT customer_ref, MAX(id) AS mid FROM udhaar_records "
                        + "WHERE shop_id = ? AND customer_name IS NOT NULL GROUP BY customer_ref) x ON u.id = x.mid WHERE u.shop_id = ?",
                rs -> { names.put(rs.getString(1), rs.getString(2)); }, shopId, shopId);
        Map<String, String> phones = new HashMap<>();
        jdbc.query("SELECT u.customer_ref, u.customer_phone FROM udhaar_records u JOIN (SELECT customer_ref, MAX(id) AS mid FROM udhaar_records "
                        + "WHERE shop_id = ? AND customer_phone IS NOT NULL GROUP BY customer_ref) x ON u.id = x.mid WHERE u.shop_id = ?",
                rs -> { phones.put(rs.getString(1), rs.getString(2)); }, shopId, shopId);
        String shopName = jdbc.queryForObject("SELECT shop_name FROM shops WHERE id = ?", String.class, shopId);
        Map<String, CustomerBalance> customers = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (UdhaarEntry e : latest) {
            String ref = e.customerRef();
            String name = names.getOrDefault(ref, e.customerName());
            String phone = phones.getOrDefault(ref, e.customerPhone());
            String st = e.balanceAfter().signum() == 0 ? "SETTLED" : (e.entryType().equals("CREDIT") ? "PARTIAL" : "OPEN");
            String text = shopName + ": Namaste" + (name == null ? "" : " " + name) + ", your udhaar balance is ₹"
                    + e.balanceAfter().setScale(2, RoundingMode.HALF_UP).toPlainString() + ". - ParchiFlow";
            customers.put(ref, new CustomerBalance(ref, name, phone, e.balanceAfter(), st, e.id(), e.createdAt(),
                    e.balanceAfter().signum() > 0 ? WhatsAppLink.build(phone, text) : null));
            total = total.add(e.balanceAfter());
        }
        List<CustomerBalance> cs = new ArrayList<>(customers.values());
        // Recent history is loaded separately, with its own LIMIT.
        List<UdhaarEntry> entries;
        if (customerRef != null && !customerRef.isBlank()) {
            cs.removeIf(c -> !c.customerRef().equals(customerRef));
            entries = jdbc.query("SELECT * FROM udhaar_records WHERE shop_id = ? AND customer_ref = ? ORDER BY id DESC LIMIT 200",
                    MAPPER, shopId, customerRef);
        } else {
            entries = jdbc.query("SELECT * FROM udhaar_records WHERE shop_id = ? ORDER BY id DESC LIMIT 200", MAPPER, shopId);
        }
        if (status != null && !status.isBlank()) {
            String st = status.trim().toUpperCase(Locale.ROOT);
            if (!List.of("OPEN", "PARTIAL", "SETTLED").contains(st)) throw new ApiException(HttpStatus.BAD_REQUEST, "status: invalid");
            cs.removeIf(c -> !c.status().equals(st));
        }
        return new UdhaarLedger(cs, entries, total.setScale(2, RoundingMode.HALF_UP));
    }

    /** Row lock via a no-op UPDATE. {@code SELECT … FOR UPDATE} is not portable to H2, which the tests run on. */
    private void lockShop(long shopId) {
        jdbc.update("UPDATE shops SET udhaar_default_limit = udhaar_default_limit WHERE id = ?", shopId);
    }

    private BigDecimal balance(long shopId, String ref) {
        List<BigDecimal> b = jdbc.queryForList("SELECT balance_after FROM udhaar_records WHERE shop_id = ? AND customer_ref = ? ORDER BY id DESC LIMIT 1",
                BigDecimal.class, shopId, ref);
        return b.isEmpty() ? BigDecimal.ZERO.setScale(2) : b.get(0);
    }

    @Transactional
    public UdhaarEntry debit(AuthUser me, CreateUdhaarRequest r, String ip) {
        if (r.entryType() != null && !r.entryType().equalsIgnoreCase("DEBIT")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "entryType: only DEBIT here; record repayments with PATCH /api/udhaar/{id}/settle");
        }
        lockShop(me.shopId());
        BigDecimal amount = r.amount().setScale(2, RoundingMode.HALF_UP);
        String name = r.customerName() == null || r.customerName().isBlank() ? null : r.customerName().trim();
        String phone = Identifiers.phoneOrNull(r.customerPhone(), "customerPhone");
        Long parchiId = r.parchiOrderId();
        if (parchiId != null) {
            List<String[]> po = jdbc.query(
                    "SELECT customer_name, customer_phone FROM parchi_orders WHERE id = ? AND shop_id = ? AND deleted_at IS NULL",
                    (rs, i) -> new String[] {rs.getString(1), rs.getString(2)}, parchiId, me.shopId());
            if (po.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
            Integer dup = jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE parchi_order_id = ? AND entry_type = 'DEBIT'", Integer.class, parchiId);
            if (dup != null && dup > 0) throw new ApiException(HttpStatus.CONFLICT, "Udhaar already recorded for this parchi");
            if (name == null) name = po.get(0)[0];
            if (phone == null) phone = po.get(0)[1];
        }
        String ref = r.customerRef();
        if (ref == null || ref.isBlank()) {
            // Reuse the customer's existing ref when the same phone already has a ledger in this shop.
            List<String> existing = phone == null ? List.of() : jdbc.queryForList(
                    "SELECT customer_ref FROM udhaar_records WHERE shop_id = ? AND customer_phone = ? ORDER BY id DESC LIMIT 1", String.class, me.shopId(), phone);
            if (!existing.isEmpty()) {
                ref = existing.get(0);
            } else {
                byte[] b = new byte[4];
                RNG.nextBytes(b);
                ref = "cust_" + HexFormat.of().formatHex(b);
            }
        } else {
            Integer known = jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE shop_id = ? AND customer_ref = ?", Integer.class, me.shopId(), ref);
            if (known == null || known == 0) throw new ApiException(HttpStatus.NOT_FOUND, "Customer not found");
        }
        BigDecimal prev = balance(me.shopId(), ref);
        BigDecimal next = prev.add(amount);
        BigDecimal limit = jdbc.queryForObject("SELECT udhaar_default_limit FROM shops WHERE id = ?", BigDecimal.class, me.shopId());
        if (!Boolean.TRUE.equals(r.overrideLimit()) && limit != null && next.compareTo(limit) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Udhaar limit of ₹" + limit.toPlainString() + " exceeded (set overrideLimit to allow)");
        }
        if (next.compareTo(new BigDecimal("99999999.99")) > 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Balance too large");
        long id = insert(me.shopId(), ref, name, phone, parchiId, "DEBIT", amount, next, r.dueDate(), "OPEN",
                r.note() == null || r.note().isBlank() ? (parchiId == null ? null : "Parchi #" + parchiId) : r.note().trim());
        if (parchiId != null) {
            jdbc.update("UPDATE parchi_orders SET payment_mode = 'UDHAAR' WHERE id = ? AND shop_id = ? AND payment_status <> 'PAID'", parchiId, me.shopId());
        }
        audit.log(AuditService.UDHAAR_DEBIT, me.userId(), me.shopId(), ip, Map.of("entryId", id, "amount", amount.toPlainString()));
        return get(me.shopId(), id);
    }

    @Transactional
    public UdhaarEntry settle(AuthUser me, long id, SettleUdhaarRequest r, String ip) {
        lockShop(me.shopId());
        List<UdhaarEntry> rows = jdbc.query("SELECT * FROM udhaar_records WHERE id = ? AND shop_id = ?", MAPPER, id, me.shopId());
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Udhaar record not found");
        UdhaarEntry rec = rows.get(0);
        BigDecimal prev = balance(me.shopId(), rec.customerRef());
        BigDecimal amount = r.amount().setScale(2, RoundingMode.HALF_UP);
        if (prev.signum() == 0) throw new ApiException(HttpStatus.CONFLICT, "Already settled");
        if (amount.compareTo(prev) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Amount exceeds the outstanding balance of ₹" + prev.toPlainString());
        }
        BigDecimal next = prev.subtract(amount);
        String status = next.signum() == 0 ? "SETTLED" : "PARTIAL";
        long newId = insert(me.shopId(), rec.customerRef(), rec.customerName(), rec.customerPhone(), rec.parchiOrderId(), "CREDIT", amount, next,
                null, status, r.note() == null || r.note().isBlank() ? null : r.note().trim());
        if (next.signum() == 0) {
            // Customer fully cleared: mark their udhaar parchis as paid.
            jdbc.update("UPDATE parchi_orders SET payment_status = 'PAID', status = CASE WHEN status = 'FINALIZED' THEN 'SETTLED' ELSE status END "
                    + "WHERE shop_id = ? AND id IN (SELECT parchi_order_id FROM udhaar_records WHERE shop_id = ? AND customer_ref = ? AND parchi_order_id IS NOT NULL)",
                    me.shopId(), me.shopId(), rec.customerRef());
        } else {
            jdbc.update("UPDATE parchi_orders SET payment_status = 'PARTIAL' WHERE shop_id = ? AND payment_status = 'UNPAID' AND id IN "
                    + "(SELECT parchi_order_id FROM udhaar_records WHERE shop_id = ? AND customer_ref = ? AND parchi_order_id IS NOT NULL)",
                    me.shopId(), me.shopId(), rec.customerRef());
        }
        audit.log(AuditService.UDHAAR_SETTLED, me.userId(), me.shopId(), ip, Map.of("entryId", newId, "amount", amount.toPlainString(), "status", status));
        return get(me.shopId(), newId);
    }

    private UdhaarEntry get(long shopId, long id) {
        return jdbc.queryForObject("SELECT * FROM udhaar_records WHERE id = ? AND shop_id = ?", MAPPER, id, shopId);
    }

    private long insert(long shopId, String ref, String name, String phone, Long parchiId, String type, BigDecimal amount, BigDecimal balance,
                        LocalDate due, String status, String note) {
        GeneratedKeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement("INSERT INTO udhaar_records (shop_id, customer_ref, customer_name, customer_phone, parchi_order_id, "
                    + "entry_type, amount, balance_after, due_date, status, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", new String[] {"id"});
            Object[] a = {shopId, ref, name, phone, parchiId, type, amount, balance, due, status, note};
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }
}
