package com.parchiflow.config;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Fail-fast configuration check (Stage 0/1 DevSecOps). Runs for every profile except `test`.
 * Instantiation of this bean happens at context start, so a bad config aborts boot.
 */
@Component
@Profile("!test")
public class StartupConfigValidator {

    public StartupConfigValidator(AppProperties props, Environment env) {
        validate(props, env);
    }

    static void validate(AppProperties props, Environment env) {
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
        OriginParser.normalize(props.cors() == null ? null : props.cors().allowedOrigin());

        if (env.acceptsProfiles(Profiles.of("prod"))) {
            String url = env.getProperty("spring.datasource.url");
            if (url == null || !url.trim().startsWith("jdbc:postgresql:")) {
                throw new IllegalStateException(
                        "Production requires DB_URL to be a Postgres JDBC URL starting with jdbc:postgresql:.");
            }
        }

        boolean swagger = props.swagger() != null && props.swagger().enabled();
        if (swagger && !env.acceptsProfiles(Profiles.of("local", "dev"))) {
            throw new IllegalStateException(
                    "SWAGGER_ENABLED=true is only allowed with SPRING_PROFILES_ACTIVE=local (or dev). Keep it false elsewhere.");
        }
    }
}
