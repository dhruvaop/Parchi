package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.parchiflow.parser.DeterministicParchiParser;
import com.parchiflow.pub.Pricing;
import com.parchiflow.share.WhatsAppLink;
import java.math.BigDecimal;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class Stage34UnitTest {
    static final DeterministicParchiParser P = new DeterministicParchiParser();

    @ParameterizedTest
    @CsvSource({"0.333,100.00,33.30", "0.250,45.50,11.38", "0.005,1.00,0.01", "0.004,1.00,0.00", "2.675,1.00,2.68", "0.125,33.33,4.17",
            "1.505,10.00,15.05", "0.333,45.50,15.15", "1.250,24.00,30.00", "0.500,27.50,13.75", "0.540,160.00,86.40", "0.001,0.01,0.00"})
    void decimalHalfUpRounding(String q, String rate, String expected) {
        BigDecimal t = Pricing.quantityLineTotal("WEIGHT", new BigDecimal(q), "KG", "KG", new BigDecimal(rate));
        assertThat(t.toPlainString()).isEqualTo(expected);
        assertThat(t.scale()).isEqualTo(2);
    }

    @Test
    void waMeEncodingIsRfc3986Utf8() {
        String text = "आटा + चीनी ₹50\nরান্না & ਤੇਲ #1 a=b 100% ஆ ఆ ಆ ആ ଆ ગ";
        String url = WhatsAppLink.build("+91 98765-43210", text);
        assertThat(url).startsWith("https://wa.me/919876543210?text=");
        String enc = url.substring(url.indexOf("text=") + 5);
        assertThat(enc).contains("%20").contains("%0A").contains("%2B").contains("%26").contains("%23").contains("%3D").contains("%25")
                .doesNotContain(" ").doesNotContain("+");
        assertThat(URLDecoder.decode(enc, StandardCharsets.UTF_8)).isEqualTo(text);
        assertThat(WhatsAppLink.build("5876543210", "x")).isEqualTo("https://wa.me/?text=x");
        assertThat(WhatsAppLink.build("javascript:alert(1)", "x")).isEqualTo("https://wa.me/?text=x");
        assertThat(WhatsAppLink.build(null, "%0A literal")).isEqualTo("https://wa.me/?text=%250A%20literal");
    }

    @Test
    void waMeCapsAt1500OnLineBoundary() {
        String line = "आधा किलो चीनी = ₹22.75\n";
        String text = line.repeat(200);
        String capped = WhatsAppLink.cap(text);
        assertThat(capped.length()).isLessThanOrEqualTo(1500);
        assertThat(capped).endsWith("\n…");
        assertThat(capped.substring(0, capped.length() - 2)).endsWith("₹22.75");
    }

    @Test
    void parserRejectsOversizedAndTooManyLines() {
        assertThatThrownBy(() -> P.parse("a".repeat(4001))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> P.parse("1 kg atta\n".repeat(51))).isInstanceOf(IllegalArgumentException.class);
        assertThat(P.parse("1 kg atta\n".repeat(50))).hasSize(50);
    }

    @Test
    void parserNormalizesNfcAndStripsControlChars() {
        // ढ़ as U+0922 U+093C (decomposed) must match the NFC alias "डेढ़"
        assertThat(P.parse("डेढ\u093C किलो आलू").get(0).qty()).isEqualByComparingTo("1.5");
        assertThat(P.parse("2\u0000 kg\u0007 atta\u200B").get(0).itemKey()).isEqualTo("atta");
        assertThat(P.parse("<img src=x onerror=alert(1)> 1 kg atta").get(0).itemKey()).isEqualTo("atta");
        assertThat(P.parse("1,5 kg atta").get(0).qty()).isNotNull();
        assertThat(P.parse("dedh sau gram kaju aur ek dozen ande")).hasSize(2);
        assertThat(P.parse("\uD800 1 kg atta").get(0).itemKey()).isEqualTo("atta");
    }

    @Test
    void parserIsFastOnHostileInput() {
        long t = System.nanoTime();
        P.parse(("₹ ".repeat(500) + "\n").repeat(3));
        P.parse("1".repeat(3999));
        assertThat((System.nanoTime() - t) / 1_000_000).isLessThan(2000);
    }
}
