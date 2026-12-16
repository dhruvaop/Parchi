package com.parchiflow.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HealthControllerTest {

    @Test
    void omitsCommitWhenUnsetOrBlank() {
        assertThat(HealthController.healthBody(null))
                .containsEntry("status", "UP")
                .containsEntry("app", "ParchiFlow")
                .containsEntry("stage", 4)
                .doesNotContainKey("commit");
        assertThat(HealthController.healthBody("  ")).doesNotContainKey("commit");
    }

    @Test
    void includesTrimmedRenderCommit() {
        assertThat(HealthController.healthBody(" abcdef0123456789abcdef0123456789abcdef01 "))
                .containsEntry("commit", "abcdef0123456789abcdef0123456789abcdef01");
    }
}
