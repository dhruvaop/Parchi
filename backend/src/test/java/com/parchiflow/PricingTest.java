package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.parchiflow.pub.Pricing;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PricingTest {
    private static BigDecimal d(String s) { return new BigDecimal(s); }

    @Test
    void unitConversionsAreExactAndHalfUp() {
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("0.500"), "KG", "KG", d("160.00"))).isEqualByComparingTo("80.00");
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("250"), "G", "KG", d("160.00"))).isEqualByComparingTo("40.00");
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("0.2"), "KG", "G", d("2.50"))).isEqualByComparingTo("500.00");
        assertThat(Pricing.quantityLineTotal("VOLUME", d("500"), "ML", "L", d("180.00"))).isEqualByComparingTo("90.00");
        assertThat(Pricing.quantityLineTotal("VOLUME", d("1.5"), "L", "ML", d("0.20"))).isEqualByComparingTo("300.00");
        assertThat(Pricing.quantityLineTotal("COUNT", d("3"), "PCS", "PKT", d("14.00"))).isEqualByComparingTo("42.00");
        // 0.125 kg * 33.33 = 4.16625 -> 4.17 ; 0.005 * 1.00 = 0.005 -> 0.01 (HALF_UP, not banker's)
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("0.125"), "KG", "KG", d("33.33"))).isEqualByComparingTo("4.17");
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("5"), "G", "KG", d("1.00"))).isEqualByComparingTo("0.01");
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("5"), "G", "KG", d("1.00")).scale()).isEqualTo(2);
        // classic float trap: 0.1 * 3 style sums stay exact
        assertThat(Pricing.quantityLineTotal("WEIGHT", d("0.3"), "KG", "KG", d("0.10"))).isEqualByComparingTo("0.03");
    }

    @Test
    void mismatchedFamiliesAreRejected() {
        assertThatThrownBy(() -> Pricing.quantityLineTotal("WEIGHT", d("1"), "KG", "L", d("1"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Pricing.quantityLineTotal("VOLUME", d("1"), "L", "KG", d("1"))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> Pricing.quantityLineTotal("WEIGHT", d("1"), "KG", "PCS", d("1"))).isInstanceOf(ApiException.class);
    }

    @Test
    void typeUnitMatrix() {
        assertThat(Pricing.unitMatchesType("WEIGHT", "G")).isTrue();
        assertThat(Pricing.unitMatchesType("WEIGHT", "ML")).isFalse();
        assertThat(Pricing.unitMatchesType("VOLUME", "L")).isTrue();
        assertThat(Pricing.unitMatchesType("COUNT", "PKT")).isTrue();
        assertThat(Pricing.unitMatchesType("AMOUNT_INR", "INR")).isTrue();
        assertThat(Pricing.unitMatchesType("AMOUNT_INR", "KG")).isFalse();
        assertThat(Pricing.unitMatchesType("???", "KG")).isFalse();
    }
}
