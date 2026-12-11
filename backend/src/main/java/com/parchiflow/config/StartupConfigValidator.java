package com.parchiflow.config;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Fail-fast configuration check (Stage 0 DevSecOps). Runs for every profile except `test`.
 * Instantiation of this bean happens at context start, so a bad config aborts boot.
 */
@Component
@Profile("!test")
public class StartupConfigValidator {

    public StartupConfigValidator(AppProperties props) {
        validate(props);
    }

    static void validate(AppProperties props) {
        String secret = props.jwt() == null ? null : props.jwt().secret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException(
                    "JWT_SECRET is not set. Generate one with `openssl rand -base64 48` and put it in your gitignored .env");
        }
        if (secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 characters (256-bit).");
        }
        String lower = secret.toLowerCase(Locale.ROOT);
        for (String bad : new String[] {"changeme", "change-me", "secret", "password", "replace", "example", "default"}) {
            if (lower.contains(bad)) {
                throw new IllegalStateException("JWT_SECRET looks like a placeholder/default value; use a random one.");
            }
        }
        String origin = props.cors() == null ? null : props.cors().allowedOrigin();
        if (origin == null || origin.isBlank() || origin.contains("*")) {
            throw new IllegalStateException("ALLOWED_ORIGIN must be one exact origin (no wildcard).");
        }
    }
}
