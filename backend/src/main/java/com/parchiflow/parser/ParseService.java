package com.parchiflow.parser;

import com.parchiflow.parser.DeterministicParchiParser.ParsedItem;
import com.parchiflow.parser.ParseDtos.ParseParchiResponse;
import com.parchiflow.parser.ParseDtos.ParsedLine;
import com.parchiflow.pub.Pricing;
import com.parchiflow.ratecard.RateCardDtos.RateCardItemDto;
import com.parchiflow.ratecard.RateCardService;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Parser + the shop's own active rate card -> priced preview. Read-only: nothing is persisted. */
@Service
public class ParseService {
    private static final BigDecimal MAX_QTY = new BigDecimal("10000");

    private final DeterministicParchiParser parser = new DeterministicParchiParser();
    private final JdbcTemplate jdbc;

    public ParseService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public DeterministicParchiParser parser() {
        return parser;
    }

    public ParseParchiResponse parse(long shopId, String rawText) {
        List<ParsedItem> items;
        try {
            items = parser.parse(rawText, true);
        } catch (IllegalArgumentException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "rawText: " + e.getMessage());
        }
        List<RateCardItemDto> card = jdbc.query("SELECT " + RateCardService.COLS + " FROM rate_card_items WHERE shop_id = ? AND active = TRUE ORDER BY id",
                RateCardService.MAPPER_ROW, shopId);
        Map<String, RateCardItemDto> byAlias = new HashMap<>();
        int maxTokens = 1;
        for (RateCardItemDto i : card) {
            List<String> keys = new ArrayList<>(i.aliases());
            keys.add(0, i.canonicalName());
            for (String k : keys) {
                String n = String.join(" ", DeterministicParchiParser.tokens(DeterministicParchiParser.norm(k)));
                if (!n.isEmpty()) {
                    byAlias.putIfAbsent(n, i);
                    maxTokens = Math.max(maxTokens, n.split(" ").length);
                }
            }
        }

        List<ParsedLine> out = new ArrayList<>();
        List<String> ignored = new ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        int unmatched = 0;
        for (ParsedItem p : items) {
            if ("no_item".equals(p.reason())) {
                ignored.add(p.rawText());
                continue;
            }
            RateCardItemDto shopItem = null;
            if (p.itemKey() != null) {
                Set<String> cat = new HashSet<>(parser.aliasesOf(p.itemKey()));
                if (p.catalogName() != null) cat.add(DeterministicParchiParser.norm(p.catalogName()));
                for (Map.Entry<String, RateCardItemDto> e : byAlias.entrySet()) {
                    if (cat.contains(e.getKey()) && (shopItem == null || e.getValue().id() < shopItem.id())) shopItem = e.getValue();
                }
            }
            if (shopItem == null) {
                List<String> toks = List.of(p.normalizedText().isEmpty() ? new String[0] : p.normalizedText().split(" "));
                outer:
                for (int len = Math.min(maxTokens, toks.size()); len >= 1; len--) {
                    for (int s = 0; s + len <= toks.size(); s++) {
                        RateCardItemDto hit = byAlias.get(String.join(" ", toks.subList(s, s + len)));
                        if (hit != null) { shopItem = hit; break outer; }
                    }
                }
            }
            List<String> warnings = new ArrayList<>();
            String type, unit, status;
            BigDecimal qty, estimate = null, snapshot = null;
            String confidence;
            if ("unrecognized_currency".equals(p.reason())) {
                warnings.add("Currency word was not recognised, so the number was not weighed in kilograms");
            }
            if (p.budgetRupees() != null) {
                type = "AMOUNT_INR";
                unit = "INR";
                qty = Pricing.qty(p.budgetRupees());
                estimate = Pricing.money(p.budgetRupees());
                confidence = shopItem != null ? "HIGH" : "MEDIUM";
            } else {
                qty = p.qty();
                unit = p.unit();
                if (qty == null) {
                    qty = BigDecimal.ONE;
                    unit = shopItem != null ? shopItem.baseUnit() : (unit != null ? unit : "PCS");
                    warnings.add("Quantity not given; assumed 1");
                } else if (unit == null) {
                    unit = shopItem != null ? shopItem.baseUnit() : "PCS";
                } else if (!p.unitExplicit() && shopItem != null && !sameFamily(unit, shopItem.baseUnit())) {
                    unit = shopItem.baseUnit();
                }
                qty = Pricing.qty(qty);
                type = typeOf(unit);
                confidence = shopItem != null && p.qty() != null ? "HIGH" : shopItem != null ? "MEDIUM" : "LOW";
            }
            if (qty.signum() <= 0 || qty.compareTo(MAX_QTY) > 0) {
                warnings.add("Quantity out of range");
                shopItem = null;
                estimate = null;
                qty = BigDecimal.ONE.setScale(3);
            }
            if (shopItem != null) {
                snapshot = shopItem.ratePerBaseUnit();
                if (!type.equals("AMOUNT_INR")) {
                    if (sameFamily(unit, shopItem.baseUnit())) {
                        estimate = Pricing.quantityLineTotal(type, qty, unit, shopItem.baseUnit(), shopItem.ratePerBaseUnit());
                    } else {
                        warnings.add("Unit does not match the shop's unit (" + shopItem.baseUnit() + ")");
                        shopItem = null;
                        snapshot = null;
                    }
                }
            }
            if (shopItem == null) {
                status = "MISSING_RATE";
                unmatched++;
                if (!type.equals("AMOUNT_INR")) estimate = null;
                warnings.add("Item not found in shop rate card");
            } else if (!shopItem.inStock()) {
                status = "OUT_OF_STOCK";
                estimate = type.equals("AMOUNT_INR") ? estimate : null;
                warnings.add("Out of stock");
            } else {
                status = "MATCHED";
            }
            if (estimate != null && !status.equals("OUT_OF_STOCK")) subtotal = subtotal.add(estimate);
            String raw = p.rawText().length() > 120 ? p.rawText().substring(0, 120) : p.rawText();
            out.add(new ParsedLine(out.size(), raw, p.normalizedText(), p.itemKey(), p.matched(), shopItem == null ? null : shopItem.id(),
                    shopItem == null ? null : shopItem.canonicalName(), type, qty, unit, p.budgetRupees() == null ? null : Pricing.money(p.budgetRupees()),
                    snapshot, estimate, status, confidence, p.reason(), warnings));
        }
        return new ParseParchiResponse(out, Pricing.money(subtotal), unmatched, ignored);
    }

    static String typeOf(String unit) {
        return switch (unit) {
            case "KG", "G" -> "WEIGHT";
            case "L", "ML" -> "VOLUME";
            default -> "COUNT";
        };
    }

    static boolean sameFamily(String a, String b) {
        return typeOf(a).equals(typeOf(b));
    }
}
