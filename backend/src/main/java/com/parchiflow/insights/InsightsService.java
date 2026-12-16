package com.parchiflow.insights;

import com.parchiflow.insights.InsightsDtos.DaySummary;
import com.parchiflow.insights.InsightsDtos.InsightsResponse;
import com.parchiflow.insights.InsightsDtos.RateChange;
import com.parchiflow.pub.Pricing;
import com.parchiflow.security.AuthUser;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Shop-scoped daily parchi, sales, and variance summary. No payment, udhaar, or notification data. */
@Service
public class InsightsService {
    static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    private final JdbcTemplate jdbc;

    public InsightsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public InsightsResponse summary(AuthUser me, int windowDays) {
        if (windowDays < 1 || windowDays > 31) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "windowDays: must be between 1 and 31");
        }
        LocalDate today = LocalDate.now(IST);
        LocalDate startDay = today.minusDays(windowDays - 1L);
        OffsetDateTime start = startDay.atStartOfDay(IST).toOffsetDateTime();

        record Slip(String status, String origin, BigDecimal estimated, BigDecimal fin, OffsetDateTime createdAt) {}
        List<Slip> slips = jdbc.query(
                "SELECT status, origin, estimated_subtotal, final_payable, created_at FROM parchi_orders "
                        + "WHERE shop_id = ? AND deleted_at IS NULL AND created_at >= ?",
                (rs, i) -> new Slip(rs.getString("status"), rs.getString("origin"), rs.getBigDecimal("estimated_subtotal"),
                        rs.getBigDecimal("final_payable"), rs.getObject("created_at", OffsetDateTime.class)),
                me.shopId(), start);

        Map<LocalDate, MutableDay> byDay = new LinkedHashMap<>();
        for (LocalDate d = startDay; !d.isAfter(today); d = d.plusDays(1)) byDay.put(d, new MutableDay());

        int parchiCount = 0;
        int customerSubmissions = 0;
        BigDecimal estimated = BigDecimal.ZERO;
        BigDecimal finalised = BigDecimal.ZERO;
        BigDecimal variance = BigDecimal.ZERO;
        for (Slip s : slips) {
            LocalDate day = s.createdAt().atZoneSameInstant(IST).toLocalDate();
            MutableDay bucket = byDay.get(day);
            if (bucket == null) continue;
            parchiCount++;
            bucket.count++;
            if ("PUBLIC".equals(s.origin())) customerSubmissions++;
            BigDecimal est = s.estimated() == null ? BigDecimal.ZERO : s.estimated();
            estimated = estimated.add(est);
            bucket.estimated = bucket.estimated.add(est);
            if ("FINALIZED".equals(s.status())) {
                BigDecimal fin = s.fin() == null ? BigDecimal.ZERO : s.fin();
                BigDecimal delta = fin.subtract(est);
                finalised = finalised.add(fin);
                variance = variance.add(delta);
                bucket.finalised = bucket.finalised.add(fin);
                bucket.variance = bucket.variance.add(delta);
            }
        }

        Integer pending = jdbc.queryForObject(
                "SELECT COUNT(*) FROM parchi_orders WHERE shop_id = ? AND deleted_at IS NULL AND status IN ('DRAFT', 'ESTIMATED', 'WEIGHING')",
                Integer.class, me.shopId());

        List<DaySummary> days = new ArrayList<>();
        byDay.forEach((date, b) -> days.add(new DaySummary(date, b.count, Pricing.money(b.estimated), Pricing.money(b.finalised), Pricing.money(b.variance))));

        List<RateChange> rates = jdbc.query(
                "SELECT i.canonical_name, h.old_rate, h.new_rate, h.changed_at FROM rate_history h "
                        + "JOIN rate_card_items i ON i.id = h.rate_card_item_id WHERE i.shop_id = ? "
                        + "ORDER BY h.changed_at DESC, h.id DESC LIMIT 5",
                (rs, i) -> new RateChange(rs.getString("canonical_name"), rs.getBigDecimal("old_rate"), rs.getBigDecimal("new_rate"),
                        rs.getObject("changed_at", OffsetDateTime.class)),
                me.shopId());

        return new InsightsResponse(windowDays, parchiCount, pending == null ? 0 : pending, customerSubmissions,
                Pricing.money(estimated), Pricing.money(finalised), Pricing.money(variance), days, rates);
    }

    private static final class MutableDay {
        int count;
        BigDecimal estimated = BigDecimal.ZERO;
        BigDecimal finalised = BigDecimal.ZERO;
        BigDecimal variance = BigDecimal.ZERO;
    }
}
