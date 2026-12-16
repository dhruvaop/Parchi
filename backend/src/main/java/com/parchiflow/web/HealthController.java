package com.parchiflow.web;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {

    @GetMapping("/api/public/health")
    public Map<String, Object> health() {
        return healthBody(System.getenv("RENDER_GIT_COMMIT"));
    }

    /**
     * {@code commit} is present only when Render sets {@code RENDER_GIT_COMMIT} on the
     * running instance. Local runs and tests omit it. The deploy smoke check waits for
     * this field so a still-serving previous instance is not treated as the new deploy.
     */
    static Map<String, Object> healthBody(String commit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("app", "ParchiFlow");
        body.put("stage", 4);
        if (commit != null && !commit.isBlank()) {
            body.put("commit", commit.trim());
        }
        return body;
    }
}
