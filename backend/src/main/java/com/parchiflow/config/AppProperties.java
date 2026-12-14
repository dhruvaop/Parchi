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

    /**
     * Per-minute limits: auth = per IP on each of POST /api/auth/register|login;
     * publicParchiPerIp / publicParchiPerShop = POST /api/public/shops/{slug}/parchis.
     */
    public record RateLimit(int authPerMinute, int publicParchiPerIp, int publicParchiPerShop) {
        public int auth() { return authPerMinute > 0 ? authPerMinute : 10; }
        public int publicIp() { return publicParchiPerIp > 0 ? publicParchiPerIp : 20; }
        public int publicShop() { return publicParchiPerShop > 0 ? publicParchiPerShop : 60; }
    }
}
