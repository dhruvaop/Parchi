package com.parchiflow.parchi;

import com.parchiflow.audit.AuditService;
import com.parchiflow.parchi.ParchiDtos.ParchiDetail;
import com.parchiflow.parchi.ParchiDtos.ParchiLineDto;
import com.parchiflow.parchi.ParchiDtos.ParchiSummary;
import com.parchiflow.parchi.ParchiDtos.ReconcileLine;
import com.parchiflow.parchi.ParchiDtos.ReconcileRequest;
import com.parchiflow.pub.Pricing;
import com.parchiflow.security.AuthUser;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shopkeeper parchi queue + weigh-in reconciliation. Every query is scoped by the principal's shop_id (cross-shop = 404). */
@Service
public class ParchiService {
    static final BigDecimal MAX_MONEY = new BigDecimal("99999999.99");
    /** Filterable Phase 1 statuses. SETTLED is not a Phase 1 status; legacy rows stay locked via FINAL. */
    static final Set<String> STATUSES = Set.of("DRAFT", "ESTIMATED", "WEIGHING", "FINALIZED", "CANCELLED");
    static final Set<String> FINAL = Set.of("FINALIZED", "SETTLED", "CANCELLED");
    static final Set<String> LINE_STATUSES = Set.of("FULFILLED", "WEIGHED", "PARTIAL", "OUT_OF_STOCK", "SUBSTITUTED");
    private static final Set<String> OPEN = Set.of("DRAFT", "ESTIMATED", "WEIGHING");

    /** Forward edges and cancel only. A same-state set, a backward move, and any move out of a terminal status are rejected. */
    public static boolean canTransition(String from, String to) {
        if (from == null || to == null || from.equals(to)) return false;
        if (!STATUSES.contains(from) || !STATUSES.contains(to)) return false;
        if (!OPEN.contains(from)) return false;
        return switch (to) {
            case "WEIGHING", "FINALIZED", "CANCELLED" -> true;
            case "ESTIMATED" -> from.equals("DRAFT");
            default -> false;
        };
    }

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ParchiService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    public List<ParchiSummary> list(AuthUser me, String status, int page, int size) {
        int sz = Math.max(1, Math.min(size, 100));
        int off = Math.max(0, Math.min(page, 10_000)) * sz;
        String base = "SELECT o.id, o.customer_name, o.customer_phone, o.origin, o.status, o.estimated_subtotal, "
                + "o.final_payable, o.version, o.created_at, o.finalized_at, o.parchi_ref, (SELECT COUNT(*) FROM parchi_lines l WHERE l.parchi_order_id = o.id) AS n "
                + "FROM parchi_orders o WHERE o.shop_id = ? AND o.deleted_at IS NULL";
        List<Object> args = new ArrayList<>(List.of(me.shopId()));
        if (status != null && !status.isBlank()) {
            String st = status.trim().toUpperCase(Locale.ROOT);
            if (!STATUSES.contains(st)) throw new ApiException(HttpStatus.BAD_REQUEST, "status: invalid");
            base += " AND o.status = ?";
            args.add(st);
        }
        base += " ORDER BY o.created_at DESC, o.id DESC LIMIT " + sz + " OFFSET " + off;
        return jdbc.query(base, (rs, i) -> new ParchiSummary(rs.getLong("id"), rs.getString("customer_name"), rs.getString("customer_phone"),
                rs.getString("origin"), rs.getString("status"),
                rs.getBigDecimal("estimated_subtotal"), rs.getBigDecimal("final_payable"), rs.getInt("n"), rs.getLong("version"),
                rs.getObject("created_at", OffsetDateTime.class), rs.getObject("finalized_at", OffsetDateTime.class), rs.getString("parchi_ref")), args.toArray());
    }

    private record Order(long id, String shopName, String upiId, String customerName, String phone, String origin, String status,
                         String raw, BigDecimal est, BigDecimal act, BigDecimal roundOff, BigDecimal fin, long version,
                         OffsetDateTime createdAt, OffsetDateTime finalizedAt, String roundMode, BigDecimal variancePct, String parchiRef) {}

    private Order order(long shopId, long id) {
        List<Order> rows = jdbc.query("SELECT o.id, o.customer_name, o.customer_phone, o.origin, o.status, o.raw_parchi_text, "
                        + "o.estimated_subtotal, o.actual_subtotal, o.round_off, o.final_payable, o.version, o.created_at, o.finalized_at, "
                        + "s.shop_name, s.upi_id, s.round_off_mode, s.variance_threshold_pct, o.parchi_ref FROM parchi_orders o "
                        + "JOIN shops s ON s.id = o.shop_id WHERE o.id = ? AND o.shop_id = ? AND o.deleted_at IS NULL",
                (rs, i) -> new Order(rs.getLong("id"), rs.getString("shop_name"), rs.getString("upi_id"), rs.getString("customer_name"), rs.getString("customer_phone"),
                        rs.getString("origin"), rs.getString("status"),
                        rs.getString("raw_parchi_text"), rs.getBigDecimal("estimated_subtotal"), rs.getBigDecimal("actual_subtotal"),
                        rs.getBigDecimal("round_off"), rs.getBigDecimal("final_payable"), rs.getLong("version"),
                        rs.getObject("created_at", OffsetDateTime.class), rs.getObject("finalized_at", OffsetDateTime.class),
                        rs.getString("round_off_mode"), rs.getBigDecimal("variance_threshold_pct"), rs.getString("parchi_ref")), id, shopId);
        if (rows.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
        return rows.get(0);
    }

    private List<ParchiLineDto> lines(long orderId) {
        return jdbc.query("SELECT l.*, i.canonical_name, i.base_unit FROM parchi_lines l LEFT JOIN rate_card_items i ON i.id = l.rate_card_item_id "
                        + "WHERE l.parchi_order_id = ? ORDER BY l.id",
                (rs, i) -> new ParchiLineDto(rs.getLong("id"), (Long) rs.getObject("rate_card_item_id"), rs.getString("canonical_name"),
                        rs.getString("raw_line_text"), rs.getString("requested_type"), rs.getBigDecimal("requested_qty"), rs.getString("requested_unit"),
                        rs.getBigDecimal("actual_qty"), rs.getString("actual_unit"), rs.getBigDecimal("unit_rate_snapshot"),
                        rs.getString("rate_unit_snapshot") != null ? rs.getString("rate_unit_snapshot") : rs.getString("base_unit"),
                        rs.getBigDecimal("estimated_line_total"), rs.getBigDecimal("actual_line_total"), rs.getString("line_status"),
                        (Long) rs.getObject("substituted_item_id"), rs.getString("substitution_note")), orderId);
    }

    public ParchiDetail detail(AuthUser me, long id) {
        return detail(order(me.shopId(), id), List.of());
    }

    private ParchiDetail detail(Order o, List<String> warnings) {
        List<ParchiLineDto> ls = lines(o.id());
        return new ParchiDetail(o.id(), o.shopName(), o.upiId(), o.customerName(), o.phone(), o.origin(), o.status(),
                o.raw(), o.est(), o.act(), o.roundOff(), o.fin(), o.version(), o.createdAt(), o.finalizedAt(), ls, warnings, o.parchiRef());
    }

    /**
     * Hide the slip. The row stays. udhaar_records is never updated or deleted: a credit already written
     * for this parchi remains on the ledger, and a later settlement may still mark this hidden row paid.
     * A missing id, another shop's id, and a slip that is already hidden are the same 404.
     */
    @Transactional
    public void delete(AuthUser me, long id, String ip) {
        List<String> status = jdbc.queryForList(
                "SELECT status FROM parchi_orders WHERE id = ? AND shop_id = ? AND deleted_at IS NULL", String.class, id, me.shopId());
        if (status.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
        if (FINAL.contains(status.get(0))) {
            throw new ApiException(HttpStatus.CONFLICT, "Parchi is " + status.get(0).toLowerCase(Locale.ROOT) + " and cannot be deleted");
        }
        int n = jdbc.update("UPDATE parchi_orders SET deleted_at = CURRENT_TIMESTAMP WHERE id = ? AND shop_id = ? AND deleted_at IS NULL "
                        + "AND status NOT IN ('FINALIZED', 'CANCELLED', 'SETTLED')",
                id, me.shopId());
        if (n != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "Parchi was modified concurrently; reload and retry");
        }
        Integer udhaar = jdbc.queryForObject("SELECT COUNT(*) FROM udhaar_records WHERE parchi_order_id = ?", Integer.class, id);
        audit.log(AuditService.PARCHI_DELETED, me.userId(), me.shopId(), ip,
                Map.of("parchiId", id, "udhaarKept", udhaar != null && udhaar > 0));
    }

    /** Pre-final slips only. The status change is in the UPDATE predicate, so a finalized row cannot be cancelled. */
    @Transactional
    public ParchiDetail cancel(AuthUser me, long id, String ip) {
        int n = jdbc.update("UPDATE parchi_orders SET status = 'CANCELLED', version = version + 1 "
                        + "WHERE id = ? AND shop_id = ? AND deleted_at IS NULL AND status IN ('DRAFT', 'ESTIMATED', 'WEIGHING')",
                id, me.shopId());
        if (n != 1) {
            List<String> status = jdbc.queryForList(
                    "SELECT status FROM parchi_orders WHERE id = ? AND shop_id = ? AND deleted_at IS NULL", String.class, id, me.shopId());
            if (status.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Parchi not found");
            throw new ApiException(HttpStatus.CONFLICT, "Parchi is " + status.get(0).toLowerCase(Locale.ROOT) + " and cannot be cancelled");
        }
        audit.log(AuditService.PARCHI_CANCELLED, me.userId(), me.shopId(), ip, Map.of("parchiId", id, "status", "CANCELLED"));
        return detail(order(me.shopId(), id), List.of());
    }

    // ------------------------------------------------------------------ reconcile

    @Transactional
    public ParchiDetail reconcile(AuthUser me, long id, ReconcileRequest r, String ip) {
        Order o = order(me.shopId(), id);
        if (FINAL.contains(o.status())) {
            throw new ApiException(HttpStatus.CONFLICT, "Parchi is already " + o.status().toLowerCase(Locale.ROOT) + "; it can no longer be edited");
        }
        boolean finalize = Boolean.TRUE.equals(r.finalizeNow()) || "FINALIZE".equalsIgnoreCase(r.action());
        if (r.action() != null && !Set.of("FINALIZE", "SAVE_WEIGHING").contains(r.action().toUpperCase(Locale.ROOT))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "action: must be SAVE_WEIGHING or FINALIZE");
        }

        // Claim the optimistic lock FIRST; everything below rolls back with it.
        int claimed = jdbc.update("UPDATE parchi_orders SET version = version + 1 WHERE id = ? AND shop_id = ? AND version = ? "
                + "AND deleted_at IS NULL AND status NOT IN ('FINALIZED', 'SETTLED', 'CANCELLED')", id, me.shopId(), r.version());
        if (claimed != 1) throw new ApiException(HttpStatus.CONFLICT, "Parchi was modified concurrently; reload and retry");

        Map<Long, ParchiLineDto> current = new LinkedHashMap<>();
        lines(id).forEach(l -> current.put(l.id(), l));
        Map<Long, ReconcileLine> updates = new HashMap<>();
        if (r.lines() != null) {
            for (ReconcileLine u : r.lines()) {
                if (!current.containsKey(u.lineId())) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.lineId: " + u.lineId() + " is not on this parchi");
                if (updates.put(u.lineId(), u) != null) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.lineId: duplicate " + u.lineId());
            }
        }
        List<String> warnings = new ArrayList<>();
        List<Object[]> lineUpdates = new ArrayList<>();
        List<Long> outOfStockIds = new ArrayList<>();
        for (ParchiLineDto l : current.values()) {
            ReconcileLine u = updates.get(l.id());
            boolean pendingLine = Set.of("PENDING", "MATCHED", "MISSING_RATE").contains(l.lineStatus());
            if (u == null && !(finalize && pendingLine)) continue;
            applyLine(me.shopId(), l, u, warnings, o.variancePct(), lineUpdates, outOfStockIds);
        }
        if (!outOfStockIds.isEmpty()) {
            jdbc.batchUpdate("UPDATE parchi_lines SET line_status = 'OUT_OF_STOCK', actual_qty = NULL, actual_unit = NULL, actual_line_total = 0.00 WHERE id = ?",
                    outOfStockIds.stream().map(x -> new Object[] {x}).toList());
        }
        if (!lineUpdates.isEmpty()) {
            jdbc.batchUpdate("UPDATE parchi_lines SET line_status = ?, actual_qty = ?, actual_unit = ?, actual_line_total = ?, unit_rate_snapshot = ?, "
                    + "rate_unit_snapshot = ?, substituted_item_id = ?, substitution_note = ? WHERE id = ?", lineUpdates);
        }

        // Totals (DECIMAL(10,2), HALF_UP, one rounding per line already applied).
        BigDecimal actual = BigDecimal.ZERO;
        for (ParchiLineDto l : lines(id)) {
            BigDecimal t = l.actualLineTotal() != null ? l.actualLineTotal()
                    : (l.lineStatus().equals("OUT_OF_STOCK") || l.estimatedLineTotal() == null ? BigDecimal.ZERO : l.estimatedLineTotal());
            actual = actual.add(t);
        }
        actual = Pricing.money(actual);
        BigDecimal roundOff = roundOff(actual, o.roundMode());
        BigDecimal fin = actual.add(roundOff);
        if (fin.compareTo(MAX_MONEY) > 0 || actual.compareTo(MAX_MONEY) > 0) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Total exceeds the maximum amount");
        }
        String status = finalize ? "FINALIZED" : "WEIGHING";
        int saved = jdbc.update("UPDATE parchi_orders SET actual_subtotal = ?, round_off = ?, final_payable = ?, status = ?, "
                        + "finalized_at = CASE WHEN ? THEN CURRENT_TIMESTAMP ELSE finalized_at END "
                        + "WHERE id = ? AND shop_id = ? AND deleted_at IS NULL",
                actual, roundOff, fin, status, finalize, id, me.shopId());
        if (saved != 1) {
            throw new ApiException(HttpStatus.CONFLICT, "Parchi was modified concurrently; reload and retry");
        }
        audit.log(finalize ? AuditService.PARCHI_FINALIZED : AuditService.PARCHI_RECONCILED, me.userId(), me.shopId(), ip,
                Map.of("parchiId", id, "linesUpdated", updates.size(), "status", status, "finalPayable", fin.toPlainString()));
        return detail(order(me.shopId(), id), warnings);
    }

    private void applyLine(long shopId, ParchiLineDto l, ReconcileLine u, List<String> warnings, BigDecimal variancePct,
                           List<Object[]> lineUpdates, List<Long> outOfStockIds) {
        String status = u == null ? "FULFILLED" : u.lineStatus().trim().toUpperCase(Locale.ROOT);
        if (!LINE_STATUSES.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines.lineStatus: must be FULFILLED, PARTIAL, OUT_OF_STOCK or SUBSTITUTED");
        }
        if (status.equals("WEIGHED")) status = "FULFILLED";
        String label = l.canonicalName() != null ? l.canonicalName() : (l.rawLineText() != null ? l.rawLineText() : "#" + l.id());
        if (status.equals("OUT_OF_STOCK")) {
            outOfStockIds.add(l.id());
            return;
        }
        BigDecimal snapshot = l.unitRateSnapshot();
        String rateUnit = l.rateUnit();
        Long substituted = l.substitutedItemId();
        String note = l.substitutionNote();
        if (status.equals("SUBSTITUTED")) {
            if (u.substitutedItemId() == null || u.substitutionNote() == null || u.substitutionNote().isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "lines: SUBSTITUTED needs substitutedItemId and substitutionNote");
            }
            List<Object[]> sub = jdbc.query("SELECT rate_per_base_unit, base_unit FROM rate_card_items WHERE id = ? AND shop_id = ? AND active = TRUE",
                    (rs, i) -> new Object[] {rs.getBigDecimal(1), rs.getString(2)}, u.substitutedItemId(), shopId);
            if (sub.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.substitutedItemId: not an active item of this shop");
            snapshot = (BigDecimal) sub.get(0)[0];                 // the only case where the snapshot may change
            rateUnit = (String) sub.get(0)[1];
            substituted = u.substitutedItemId();
            note = u.substitutionNote().trim();
        } else if (snapshot == null && u != null && u.overrideUnitRate() != null) {
            snapshot = Pricing.money(u.overrideUnitRate());          // first-time rate for a MISSING_RATE line
            rateUnit = l.requestedType().equals("AMOUNT_INR") ? null : (u.actualUnit() != null ? u.actualUnit().trim().toUpperCase(Locale.ROOT) : l.requestedUnit());
        }

        BigDecimal actualQty = u == null ? null : u.actualQty();
        String actualUnit = u == null || u.actualUnit() == null ? null : u.actualUnit().trim().toUpperCase(Locale.ROOT);
        BigDecimal total;
        if (l.requestedType().equals("AMOUNT_INR")) {
            if (actualQty != null && actualQty.signum() > 0 && snapshot != null && rateUnit != null) {
                if (actualUnit == null) actualUnit = rateUnit;
                total = price(actualQty, actualUnit, rateUnit, snapshot);
            } else {
                actualQty = null;
                actualUnit = null;
                total = Pricing.money(l.requestedQty());           // budget line billed at the requested rupees
            }
        } else {
            if (actualQty == null) {
                if (status.equals("PARTIAL")) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.actualQty: required for PARTIAL");
                actualQty = l.requestedQty();
                actualUnit = l.requestedUnit();
            }
            if (actualUnit == null) actualUnit = l.requestedUnit();
            if (actualQty.signum() <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.actualQty: must be > 0 (use OUT_OF_STOCK)");
            if (snapshot == null || snapshot.signum() <= 0) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "No rate for '" + label + "': enter overrideUnitRate or mark OUT_OF_STOCK");
            }
            total = price(actualQty, actualUnit, rateUnit == null ? l.requestedUnit() : rateUnit, snapshot);
            // Over/under-pour visibility (warning only in the MVP).
            BigDecimal req = toUnit(l.requestedQty(), l.requestedUnit(), actualUnit);
            if (req != null && req.signum() > 0 && variancePct != null) {
                BigDecimal pct = actualQty.subtract(req).abs().multiply(new BigDecimal("100")).divide(req, 2, RoundingMode.HALF_UP);
                if (pct.compareTo(variancePct) > 0) warnings.add(label + ": weighed " + pct.toPlainString() + "% off the request");
            }
        }
        lineUpdates.add(new Object[] {status, actualQty == null ? null : Pricing.qty(actualQty), actualUnit, total, snapshot, rateUnit, substituted, note, l.id()});
    }

    private static BigDecimal price(BigDecimal qty, String unit, String rateUnit, BigDecimal rate) {
        BigDecimal inBase = toUnit(Pricing.qty(qty), unit, rateUnit);
        if (inBase == null) throw new ApiException(HttpStatus.BAD_REQUEST, "lines.actualUnit: " + unit + " does not match " + rateUnit);
        BigDecimal t = Pricing.money(inBase.multiply(rate));
        if (t.compareTo(MAX_MONEY) > 0) throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "Line total exceeds the maximum amount");
        return t;
    }

    /** Exact unit conversion within a family; null when families differ. PCS and PKT are both counts. */
    static BigDecimal toUnit(BigDecimal q, String from, String to) {
        if (from == null || to == null) return null;
        if (from.equals(to)) return q;
        BigDecimal k = new BigDecimal("1000");
        return switch (from + ">" + to) {
            case "KG>G", "L>ML" -> q.multiply(k);
            case "G>KG", "ML>L" -> q.divide(k);
            case "PCS>PKT", "PKT>PCS" -> q;
            default -> null;
        };
    }

    static BigDecimal roundOff(BigDecimal subtotal, String mode) {
        return switch (mode == null ? "NONE" : mode) {
            case "NEAREST_RUPEE" -> subtotal.setScale(0, RoundingMode.HALF_UP).subtract(subtotal).setScale(2);
            case "FLOOR_RUPEE" -> subtotal.setScale(0, RoundingMode.FLOOR).subtract(subtotal).setScale(2);
            default -> BigDecimal.ZERO.setScale(2);
        };
    }
}
