package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.parchiflow.parser.DeterministicParchiParser;
import com.parchiflow.parser.DeterministicParchiParser.ParsedItem;
import com.parchiflow.shop.ShopService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** UI dictionaries and the parser dictionary for the spec's twelve languages. */
class DictionaryCompletenessTest {
    static final List<String> LANGS = List.of("en", "hi", "bn", "gu", "mr", "ta", "te", "kn", "ml", "pa", "or", "as");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{(\\w+)}");

    @Test
    void uiHasExactly12Languages() throws Exception {
        JsonNode ui = JSON.readTree(Files.readString(Path.of("../frontend/src/i18n/messages.json")));
        assertThat(ui.fieldNames()).toIterable().containsExactlyInAnyOrderElementsOf(LANGS);
        assertThat(ShopService.LANGUAGES).containsExactlyInAnyOrderElementsOf(LANGS);
    }

    @Test
    void uiKeysComplete() throws Exception {
        JsonNode ui = JSON.readTree(Files.readString(Path.of("../frontend/src/i18n/messages.json")));
        Set<String> enKeys = new HashSet<>();
        ui.get("en").fieldNames().forEachRemaining(enKeys::add);
        Set<String> enPlaceholders = placeholders(ui.get("en"));
        for (String lang : LANGS) {
            Set<String> keys = new HashSet<>();
            ui.get(lang).fields().forEachRemaining(e -> {
                keys.add(e.getKey());
                assertThat(e.getValue().asText().trim()).as(lang + " " + e.getKey()).isNotEmpty();
            });
            assertThat(keys).as(lang).isEqualTo(enKeys);
            assertThat(placeholders(ui.get(lang))).as(lang).isEqualTo(enPlaceholders);
        }
    }

    @Test
    void noDeferredScreens() throws Exception {
        String raw = Files.readString(Path.of("../frontend/src/i18n/messages.json")).toLowerCase();
        assertThat(raw).doesNotContain("udhaar").doesNotContain("whatsapp").doesNotContain("payment");
    }

    @Test
    void parserDictionaryCoversAll12Languages() throws Exception {
        JsonNode dict = JSON.readTree(Files.readString(Path.of("src/main/resources/parser/multilang_dictionary.json")));
        Map<String, String> digits = Map.ofEntries(
                Map.entry("hi", "०१२३४५६७८९"), Map.entry("mr", "०१२३४५६७८९"),
                Map.entry("bn", "০১২৩৪৫৬৭৮৯"), Map.entry("as", "০১২৩৪৫৬৭৮৯"),
                Map.entry("gu", "૦૧૨૩૪૫૬૭૮૯"), Map.entry("pa", "੦੧੨੩੪੫੬੭੮੯"), Map.entry("or", "୦୧୨୩୪୫୬୭୮୯"),
                Map.entry("ta", "௦௧௨௩௪௫௬௭௮௯"), Map.entry("te", "౦౧౨౩౪౫౬౭౮౯"),
                Map.entry("kn", "೦೧೨೩೪೫೬೭೮೯"), Map.entry("ml", "൦൧൨൩൪൫൬൭൮൯"));
        JsonNode digitMap = dict.get("digits");
        for (var e : digits.entrySet()) {
            for (int i = 0; i < 10; i++) {
                String glyph = String.valueOf(e.getValue().charAt(i));
                assertThat(digitMap.path(glyph).asText()).as(e.getKey() + " digit " + i).isEqualTo(Integer.toString(i));
            }
        }
        Map<String, String> half = Map.ofEntries(
                Map.entry("en", "half"), Map.entry("hi", "आधा"), Map.entry("mr", "अर्धा"),
                Map.entry("bn", "আধা"), Map.entry("as", "আধা"), Map.entry("gu", "અડધો"),
                Map.entry("pa", "ਅੱਧਾ"), Map.entry("or", "ଅଧା"), Map.entry("ta", "அரை"),
                Map.entry("te", "అర్ధ"), Map.entry("kn", "ಅರ್ಧ"), Map.entry("ml", "അര"));
        Map<String, String> unit = Map.ofEntries(
                Map.entry("en", "kg"), Map.entry("hi", "किलो"), Map.entry("mr", "किलो"),
                Map.entry("bn", "কেজি"), Map.entry("as", "কেজি"), Map.entry("gu", "કિલો"),
                Map.entry("pa", "ਕਿਲੋ"), Map.entry("or", "କିଲୋ"), Map.entry("ta", "கிலோ"),
                Map.entry("te", "కిలో"), Map.entry("kn", "ಕಿಲೋ"), Map.entry("ml", "കിലോ"));
        Map<String, String> budget = Map.ofEntries(
                Map.entry("en", "rupee"), Map.entry("hi", "रुपये"), Map.entry("mr", "रुपये"),
                Map.entry("bn", "টাকা"), Map.entry("as", "টকা"), Map.entry("gu", "રૂપિયા"),
                Map.entry("pa", "ਰੁਪਏ"), Map.entry("or", "ଟଙ୍କା"), Map.entry("ta", "ரூபாய்"),
                Map.entry("te", "రూపాయ"), Map.entry("kn", "ರೂಪಾಯಿ"), Map.entry("ml", "രൂപ"));
        String budgetSrc = dict.get("budget").toString();
        for (String lang : LANGS) {
            assertThat(dict.get("tokenValues").has(half.get(lang))).as(lang + " fraction").isTrue();
            assertThat(dict.get("unitAliases").path(unit.get(lang)).asText()).as(lang + " unit").isEqualTo("KG");
            assertThat(budgetSrc).as(lang + " budget").contains(budget.get(lang));
        }
        Set<String> scripts = Set.of("deva", "beng", "guru", "gujr", "orya", "taml", "telu", "knda", "mlym", "latn");
        for (JsonNode item : dict.get("items")) {
            Set<String> seen = new HashSet<>();
            Set<String> own = new HashSet<>();
            for (JsonNode alias : item.get("aliases")) {
                String raw = alias.asText();
                String key = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC).trim().toLowerCase();
                assertThat(own.add(key)).as(item.get("itemKey") + " duplicate " + key).isTrue();
                seen.add(scriptOf(raw));
            }
            assertThat(seen).as(item.get("itemKey").asText()).containsAll(scripts);
        }
        assertThat(aliasItem(dict, "চেনি")).isEqualTo("sugar");
        assertThat(aliasItem(dict, "জিৰা")).isEqualTo("cumin_seeds");
    }

    @Test
    void eachLanguageParsesANativeLine() {
        DeterministicParchiParser parser = new DeterministicParchiParser();
        Map<String, String> lines = Map.ofEntries(
                Map.entry("en", "2 kg atta"),
                Map.entry("hi", "२ किलो आटा"),
                Map.entry("mr", "अर्धा किलो आटा"),
                Map.entry("bn", "২ কেজি আটা"),
                Map.entry("as", "আধা কেজি চেনি"),
                Map.entry("gu", "૨ કિલો ઘઉંનો લોટ"),
                Map.entry("pa", "੨ ਕਿਲੋ ਆਟਾ"),
                Map.entry("or", "୨ କିଲୋ ଅଟା"),
                Map.entry("ta", "2 கிலோ கோதுமை மாவு"),
                Map.entry("te", "౨ కిలో గోధుమ పిండి"),
                Map.entry("kn", "೨ ಕಿಲೋ ಗೋಧಿ ಹಿಟ್ಟು"),
                Map.entry("ml", "൨ കിലോ ഗോതമ്പ് പൊടി"));
        Map<String, String> expect = Map.of("as", "sugar");
        for (var e : lines.entrySet()) {
            List<ParsedItem> parsed = parser.parse(e.getValue());
            assertThat(parsed).as(e.getKey()).isNotEmpty();
            assertThat(parsed.get(0).matched()).as(e.getKey()).isTrue();
            assertThat(parsed.get(0).itemKey()).as(e.getKey()).isEqualTo(expect.getOrDefault(e.getKey(), "atta"));
        }
        List<ParsedItem> budget = parser.parse("৫০ টকাৰ জিৰা");
        assertThat(budget).hasSize(1);
        assertThat(budget.get(0).itemKey()).isEqualTo("cumin_seeds");
        assertThat(budget.get(0).budgetRupees()).isEqualByComparingTo("50");
    }

    @Test
    void inflectedIndicCurrencyIsAnAmountNotAWeight() {
        DeterministicParchiParser parser = new DeterministicParchiParser();
        // টাকাৰ is Bengali টাকা with the Assamese genitive ৰ. It used to become 50 KG and no warning.
        for (String line : List.of(
                "৫০ টাকাৰ জিৰা",
                "৫০ টাকার জিরা",
                "৫০ টাকাকে জিৰা",
                "৫০ টাকাৰ মান জিৰা",
                "50 रुपये का jeera",
                "50 रुपयेका jeera",
                "50 रु. jeera",
                "५० रुपये जीरा")) {
            List<ParsedItem> parsed = parser.parse(line);
            assertThat(parsed).as(line).hasSize(1);
            assertThat(parsed.get(0).itemKey()).as(line).isEqualTo("cumin_seeds");
            assertThat(parsed.get(0).budgetRupees()).as(line).isEqualByComparingTo("50");
            assertThat(parsed.get(0).qty()).as(line).isNull();
            assertThat(parsed.get(0).unit()).as(line).isNull();
        }
    }

    private static String aliasItem(JsonNode dict, String alias) {
        for (JsonNode item : dict.get("items")) {
            for (JsonNode a : item.get("aliases")) {
                if (a.asText().equals(alias)) return item.get("itemKey").asText();
            }
        }
        return null;
    }

    private static String scriptOf(String text) {
        for (int i = 0; i < text.length(); i++) {
            int c = text.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) return "deva";
            if (c >= 0x0980 && c <= 0x09FF) return "beng";
            if (c >= 0x0A00 && c <= 0x0A7F) return "guru";
            if (c >= 0x0A80 && c <= 0x0AFF) return "gujr";
            if (c >= 0x0B00 && c <= 0x0B7F) return "orya";
            if (c >= 0x0B80 && c <= 0x0BFF) return "taml";
            if (c >= 0x0C00 && c <= 0x0C7F) return "telu";
            if (c >= 0x0C80 && c <= 0x0CFF) return "knda";
            if (c >= 0x0D00 && c <= 0x0D7F) return "mlym";
        }
        return "latn";
    }

    private static Set<String> placeholders(JsonNode lang) {
        Set<String> found = new HashSet<>();
        lang.fields().forEachRemaining(e -> {
            Matcher m = PLACEHOLDER.matcher(e.getValue().asText());
            while (m.find()) found.add(e.getKey() + ":" + m.group(1));
        });
        return found;
    }
}
