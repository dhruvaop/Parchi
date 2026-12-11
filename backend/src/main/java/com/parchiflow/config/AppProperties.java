package com.parchiflow.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Typed view of the `app.*` settings. Secrets are never logged or serialized. */
@ConfigurationProperties(prefix = "app")
public record AppProperties(Jwt jwt, Cors cors, Ai ai, Swagger swagger, RateLimit rateLimit) {

    public record Jwt(String secret, int accessTtlMinutes) {
        @Override
        public String toString() { // never leak the secret via logging/actuator
            return "Jwt[secret=***, accessTtlMinutes=" + accessTtlMinutes + "]";
        }
    }

    public record Cors(String allowedOrigin) {}

    public record Ai(boolean enabled) {}

    public record Swagger(boolean enabled) {}

    /** Max requests per minute per client IP on each of POST /api/auth/register and /api/auth/login. */
    public record RateLimit(int authPerMinute) {}
}
