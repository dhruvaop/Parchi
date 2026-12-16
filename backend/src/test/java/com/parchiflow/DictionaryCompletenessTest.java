package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.parchiflow.shop.ShopService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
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

    private static Set<String> placeholders(JsonNode lang) {
        Set<String> found = new HashSet<>();
        lang.fields().forEachRemaining(e -> {
            Matcher m = PLACEHOLDER.matcher(e.getValue().asText());
            while (m.find()) found.add(e.getKey() + ":" + m.group(1));
        });
        return found;
    }
}
