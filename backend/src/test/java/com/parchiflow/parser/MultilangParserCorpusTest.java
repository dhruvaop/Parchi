package com.parchiflow.parser;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.parchiflow.parser.DeterministicParchiParser.ParsedItem;
import com.parchiflow.share.WhatsAppLink;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** Runs all 98 team corpus cases (12 languages) against the shipped parser + wa.me encoder. */
class MultilangParserCorpusTest {

    static final DeterministicParchiParser PARSER = new DeterministicParchiParser();
    static final List<String> PASSED = new ArrayList<>();

    static Stream<Arguments> cases() throws Exception {
        try (InputStream in = MultilangParserCorpusTest.class.getResourceAsStream("/multilang_parser_corpus.json")) {
            JsonNode root = new ObjectMapper().readTree(in);
            List<Arguments> out = new ArrayList<>();
            root.get("test_cases").forEach(tc -> out.add(Arguments.of(tc.get("id").asText() + " [" + tc.get("language").asText() + "] "
                    + tc.get("category").asText(), tc)));
            assertThat(out).hasSize(98);
            return out.stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void corpusCase(String name, JsonNode tc) {
        String input = tc.get("input").asText();
        List<JsonNode> expected = new ArrayList<>();
        if (tc.has("expected")) expected.add(tc.get("expected")); else tc.get("expectedItems").forEach(expected::add);
        List<ParsedItem> got = PARSER.parse(input);
        assertThat(got).as(name + " item count; got " + got).hasSize(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            JsonNode e = expected.get(i);
            ParsedItem g = got.get(i);
            String ctx = name + " item " + i + " got " + g;
            assertThat(g.matched()).as(ctx).isEqualTo(e.get("matched").asBoolean());
            assertThat(g.itemKey()).as(ctx).isEqualTo(e.get("itemKey").isNull() ? null : e.get("itemKey").asText());
            assertDec(g.qty(), e.get("qty"), ctx + " qty");
            assertThat(g.unit()).as(ctx + " unit").isEqualTo(e.get("unit").isNull() ? null : e.get("unit").asText());
            assertDec(g.budgetRupees(), e.get("budgetRupees"), ctx + " budget");
            if (e.has("reason")) assertThat(g.reason()).as(ctx).isEqualTo(e.get("reason").asText());
        }
        if (tc.has("waMeUrl")) {
            assertThat(WhatsAppLink.build(null, input)).as(name + " wa.me").isEqualTo(tc.get("waMeUrl").asText());
        }
        if (tc.has("decodedText")) {
            assertThat(PARSER.clean(input)).isEqualTo(PARSER.clean(tc.get("decodedText").asText()));
        }
        synchronized (PASSED) { PASSED.add(name); }
    }

    private static void assertDec(BigDecimal got, JsonNode exp, String ctx) {
        if (exp == null || exp.isNull()) {
            assertThat(got).as(ctx).isNull();
        } else {
            assertThat(got).as(ctx).isNotNull();
            assertThat(got.compareTo(new BigDecimal(exp.asText()))).as(ctx + " got " + got + " exp " + exp).isZero();
        }
    }

    @AfterAll
    static void summary() {
        System.out.println("MULTILANG CORPUS: " + PASSED.size() + "/98 passed");
    }
}
