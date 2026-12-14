package com.parchiflow.parchi;

import com.parchiflow.parchi.ParchiDtos.ParchiLineDto;
import java.math.BigDecimal;
import java.util.List;

/** Plain-text bill for WhatsApp. Money always rendered from BigDecimal with 2 dp (toPlainString). */
public final class ShareText {
    private ShareText() {}

    static String money(BigDecimal b) {
        return b == null ? "-" : "₹" + b.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    static String unit(String u) {
        if (u == null) return "";
        return switch (u) {
            case "KG" -> "kg"; case "G" -> "g"; case "L" -> "L"; case "ML" -> "ml"; case "PCS" -> "pcs"; case "PKT" -> "pkt"; default -> u;
        };
    }

    public static String forParchi(String shop, long id, String customer, String status, List<ParchiLineDto> lines,
                                   BigDecimal est, BigDecimal actual, BigDecimal roundOff, BigDecimal fin) {
        return capPreservingFooter(parts(shop, id, customer, status, lines, est, actual, roundOff, fin));
    }

    public record Parts(String header, List<String> items, String footer) {}

    /** Keeps the 1,500-char cap but NEVER drops the footer (Subtotal/Round-off/Total or Estimate): item lines are cut with "… +N more". */
    static String capPreservingFooter(Parts p) {
        String full = p.header() + String.join("", p.items()) + p.footer();
        if (full.length() <= com.parchiflow.share.WhatsAppLink.MAX_TEXT_CHARS) return full;
        int total = p.items().size();
        for (int keep = total - 1; keep >= 0; keep--) {
            StringBuilder sb = new StringBuilder(p.header());
            for (int i = 0; i < keep; i++) sb.append(p.items().get(i));
            sb.append("… +").append(total - keep).append(" more\n").append(p.footer());
            if (sb.length() <= com.parchiflow.share.WhatsAppLink.MAX_TEXT_CHARS) return sb.toString();
        }
        return com.parchiflow.share.WhatsAppLink.cap(full);
    }

    static Parts parts(String shop, long id, String customer, String status, List<ParchiLineDto> lines,
                       BigDecimal est, BigDecimal actual, BigDecimal roundOff, BigDecimal fin) {
        boolean done = status.equals("FINALIZED") || status.equals("SETTLED");
        StringBuilder head = new StringBuilder();
        head.append(shop).append(" - Parchi #").append(id).append('\n');
        if (customer != null) head.append(customer).append('\n');
        List<String> items = new java.util.ArrayList<>();
        int n = 1;
        for (ParchiLineDto l : lines) {
            StringBuilder sb = new StringBuilder();
            String name = l.canonicalName() != null ? l.canonicalName() : (l.rawLineText() != null ? l.rawLineText() : "Item");
            sb.append(n++).append(". ").append(name);
            if (l.lineStatus().equals("OUT_OF_STOCK")) {
                sb.append(" - out of stock\n");
                items.add(sb.toString());
                continue;
            }
            BigDecimal q = l.actualQty() != null ? l.actualQty() : (l.requestedType().equals("AMOUNT_INR") ? null : l.requestedQty());
            String u = l.actualQty() != null ? l.actualUnit() : l.requestedUnit();
            if (q != null) sb.append(' ').append(q.stripTrailingZeros().toPlainString()).append(' ').append(unit(u));
            if (l.requestedType().equals("AMOUNT_INR") && l.actualQty() == null) sb.append(" (").append(money(l.requestedQty())).append(" worth)");
            BigDecimal t = l.actualLineTotal() != null ? l.actualLineTotal() : l.estimatedLineTotal();
            if (l.unitRateSnapshot() != null && q != null && !l.requestedType().equals("AMOUNT_INR")) {
                sb.append(" x ").append(money(l.unitRateSnapshot())).append('/').append(unit(l.rateUnit()));
            }
            sb.append(" = ").append(t == null ? "rate pending" : money(t)).append('\n');
            items.add(sb.toString());
        }
        StringBuilder sb = new StringBuilder();
        if (done) {
            sb.append("Subtotal: ").append(money(actual)).append('\n');
            if (roundOff != null && roundOff.signum() != 0) sb.append("Round-off: ").append(money(roundOff)).append('\n');
            sb.append("Total: ").append(money(fin)).append('\n');
        } else {
            sb.append("Estimate: ").append(money(actual != null ? actual : est)).append('\n');
        }
        sb.append("- ParchiFlow");
        return new Parts(head.toString(), items, sb.toString());
    }
}
