package com.parchiflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.parchiflow.config.OriginParser;
import org.junit.jupiter.api.Test;

class OriginParserTest {

    @Test
    void trimsAndNormalisesValidOrigins() {
        assertThat(OriginParser.normalize("  http://localhost:5173  ")).isEqualTo("http://localhost:5173");
        assertThat(OriginParser.normalize("https://App.Parchiflow.IN/")).isEqualTo("https://app.parchiflow.in");
        assertThat(OriginParser.normalize("https://example.com:8443")).isEqualTo("https://example.com:8443");
    }

    @Test
    void rejectsEverythingElse() {
        for (String bad : new String[] {null, "", "   ", "*", "http://*.example.com", "https://a.com,https://b.com", "localhost:5173",
                "ftp://example.com", "javascript:alert(1)", "http://example.com/path", "http://example.com?x=1", "http://example.com#f",
                "http://user:pw@example.com", "http://exa mple.com", "http://", "null", "http://exa\nmple.com"}) {
            assertThatThrownBy(() -> OriginParser.normalize(bad)).as("origin=%s", bad).isInstanceOf(IllegalStateException.class);
        }
    }
}
