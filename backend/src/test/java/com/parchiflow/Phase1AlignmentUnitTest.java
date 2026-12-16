package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.parchiflow.parser.DeterministicParchiParser;
import com.parchiflow.parser.DeterministicParchiParser.ParsedItem;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** File and parser checks that do not need a database. */
class Phase1AlignmentUnitTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void assameseIsNotABengaliCopy() throws Exception {
        JsonNode ui = JSON.readTree(Files.readString(Path.of("../frontend/src/i18n/messages.json")));
        JsonNode as = ui.get("as");
        JsonNode bn = ui.get("bn");
        List<String> same = new ArrayList<>();
        as.fieldNames().forEachRemaining(key -> {
            if (as.get(key).asText().equals(bn.get(key).asText())) same.add(key);
        });
        assertThat(same.size() * 1.0 / as.size()).isLessThanOrEqualTo(0.10);
        as.forEach(value -> assertThat(value.asText()).doesNotContain("র"));
    }

    @Test
    void readmeHasNoGithubCreditAndOldSpecsAreGone() throws Exception {
        String readme = Files.readString(Path.of("../README.md"));
        String creator = readme.substring(readme.indexOf("## Creator"));
        assertThat(creator).contains("Created by Dhruva Bhattacharya");
        assertThat(creator).doesNotContain("http");
        assertThat(Files.exists(Path.of("../docs/ParchiFlow_Technical_Specification.pdf"))).isFalse();
        assertThat(Files.exists(Path.of("../docs/ParchiFlow_Technical_Specification.docx"))).isFalse();
        String lower = readme.toLowerCase();
        assertThat(lower).doesNotContain("paymentstatus").doesNotContain("settled");
    }

    @Test
    void spaCspIsEnforcedForWikimediaImages() throws Exception {
        JsonNode vercel = JSON.readTree(Files.readString(Path.of("../frontend/vercel.json")));
        StringBuilder policies = new StringBuilder();
        vercel.get("headers").forEach(block -> block.get("headers").forEach(header -> {
            policies.append(header.get("key").asText()).append('=').append(header.get("value").asText()).append('\n');
        }));
        String text = policies.toString();
        assertThat(text).contains("Content-Security-Policy=");
        assertThat(text).doesNotContain("Content-Security-Policy-Report-Only");
        assertThat(text).contains("img-src 'self' data: https://upload.wikimedia.org");
        assertThat(text).contains("connect-src 'self' https://parchiflow-api.onrender.com");
        assertThat(text).contains("sha256-kAApudxpTi9mfjlC9lC8ZaS9xFHU9/NLLbB173MU7SU=");
        assertThat(text).doesNotContain("https://*.onrender.com");
    }

    @Test
    void parserStripsJoinersNormalizesAndWarnsOnMisspeltCurrency() {
        DeterministicParchiParser parser = new DeterministicParchiParser();
        assertThat(DeterministicParchiParser.norm("আ\u200Cটা")).isEqualTo(DeterministicParchiParser.norm("আটা"));
        List<ParsedItem> rice = parser.parse("২ কেজি চাউল");
        assertThat(rice).isNotEmpty();
        assertThat(rice.get(0).itemKey()).isEqualTo("rice");
        List<ParsedItem> miss = parser.parse("50 ruppes jeera");
        assertThat(miss).isNotEmpty();
        assertThat(miss.get(0).reason()).isEqualTo("unrecognized_currency");
        assertThat(miss.get(0).qty()).isNull();
        assertThat(miss.get(0).unit()).isNull();
    }
}
