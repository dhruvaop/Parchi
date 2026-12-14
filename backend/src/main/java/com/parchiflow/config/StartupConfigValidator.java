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
            requireProdPostgresUrl(env.getProperty("spring.datasource.url"));
        }

        boolean swagger = props.swagger() != null && props.swagger().enabled();
        if (swagger && !env.acceptsProfiles(Profiles.of("local", "dev"))) {
            throw new IllegalStateException(
                    "SWAGGER_ENABLED=true is only allowed with SPRING_PROFILES_ACTIVE=local (or dev). Keep it false elsewhere.");
        }
    }

    /** Prod must use the direct Neon host with certificate verification. The pooler is transaction-mode and is refused. */
    static void requireProdPostgresUrl(String url) {
        if (url == null || !url.trim().startsWith("jdbc:postgresql:")) {
            throw new IllegalStateException(
                    "Production requires DB_URL to be a Postgres JDBC URL starting with jdbc:postgresql:.");
        }
        String trimmed = url.trim();
        if (postgresHost(trimmed).toLowerCase(Locale.ROOT).contains("-pooler")) {
            throw new IllegalStateException(
                    "Production DB_URL must use the direct Neon host, not a -pooler endpoint.");
        }
        if (!queryParamEquals(trimmed, "sslmode", "verify-full")) {
            throw new IllegalStateException("Production DB_URL must include sslmode=verify-full.");
        }
    }

    private static String postgresHost(String jdbcUrl) {
        String rest = jdbcUrl.substring("jdbc:postgresql:".length());
        if (rest.startsWith("//")) rest = rest.substring(2);
        int cut = rest.length();
        int slash = rest.indexOf('/');
        int q = rest.indexOf('?');
        if (slash >= 0) cut = Math.min(cut, slash);
        if (q >= 0) cut = Math.min(cut, q);
        String authority = rest.substring(0, cut);
        int at = authority.lastIndexOf('@');
        if (at >= 0) authority = authority.substring(at + 1);
        if (authority.startsWith("[")) {
            int end = authority.indexOf(']');
            return end < 0 ? authority : authority.substring(1, end);
        }
        int colon = authority.lastIndexOf(':');
        if (colon > 0 && authority.indexOf(':') == colon) return authority.substring(0, colon);
        return authority;
    }

    private static boolean queryParamEquals(String jdbcUrl, String name, String value) {
        int q = jdbcUrl.indexOf('?');
        if (q < 0 || q == jdbcUrl.length() - 1) return false;
        for (String part : jdbcUrl.substring(q + 1).split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name) && part.substring(eq + 1).equals(value)) return true;
        }
        return false;
    }
}
