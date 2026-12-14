package com.parchiflow.pub;

import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Set;
import org.springframework.http.HttpStatus;

/** Server-side pricing. BigDecimal only; HALF_UP; money scale 2, quantity scale 3. Pure functions. */
public final class Pricing {
    public static final Set<String> TYPES = Set.of("WEIGHT", "VOLUME", "COUNT", "AMOUNT_INR");
    private static final BigDecimal THOUSAND = new BigDecimal("1000");

    private Pricing() {}

    public static BigDecimal qty(BigDecimal q) {
        return q.setScale(3, RoundingMode.HALF_UP);
    }

    public static BigDecimal money(BigDecimal m) {
        return m.setScale(2, RoundingMode.HALF_UP);
    }

    /** Allowed request units for a requested type. */
    public static boolean unitMatchesType(String type, String unit) {
        return switch (type) {
            case "WEIGHT" -> unit.equals("G") || unit.equals("KG");
            case "VOLUME" -> unit.equals("ML") || unit.equals("L");
            case "COUNT" -> unit.equals("PCS") || unit.equals("PKT");
            case "AMOUNT_INR" -> unit.equals("INR");
            default -> false;
        };
    }

    /** estimated_line_total for a quantity line against an item priced per baseUnit. Throws 400 on a unit-family mismatch. */
    public static BigDecimal quantityLineTotal(String type, BigDecimal qty, String unit, String baseUnit, BigDecimal ratePerBaseUnit) {
        BigDecimal inBase;
        if (unit.equals(baseUnit)) {
            inBase = qty;
        } else if (unit.equals("KG") && baseUnit.equals("G")) {
            inBase = qty.multiply(THOUSAND);
        } else if (unit.equals("G") && baseUnit.equals("KG")) {
            inBase = qty.divide(THOUSAND);          // exact: dividing by 10^3 never needs rounding
        } else if (unit.equals("L") && baseUnit.equals("ML")) {
            inBase = qty.multiply(THOUSAND);
        } else if (unit.equals("ML") && baseUnit.equals("L")) {
            inBase = qty.divide(THOUSAND);
        } else if (type.equals("COUNT") && isCountUnit(unit) && isCountUnit(baseUnit)) {
            inBase = qty;                            // PCS and PKT are both "count" units
        } else {
            throw new ApiException(HttpStatus.BAD_REQUEST, "lines: unit " + unit + " does not match the item's unit " + baseUnit);
        }
        return money(inBase.multiply(ratePerBaseUnit));
    }

    private static boolean isCountUnit(String u) {
        return u.equals("PCS") || u.equals("PKT");
    }
}
