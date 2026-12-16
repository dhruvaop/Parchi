package com.parchiflow.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Duration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * Refresh cookie. Path is only {@code /api/auth}, so the token is not sent to parchi, shop, or rate-card calls.
 * SameSite=None; Secure is required because the SPA (Vercel) and the API (Render) are different sites:
 * SameSite=Lax is not attached to a cross-site {@code fetch}, so a reload could not renew the session.
 * Chrome accepts a Secure cookie on http://localhost, which is what the Vite dev proxy uses.
 */
public final class RefreshCookie {
    public static final String NAME = "pf_refresh";
    public static final String XSRF = "XSRF-TOKEN";
    public static final String PATH = "/api/auth";
    /** 7 days. Rotation does not extend this. */
    public static final Duration MAX_AGE = Duration.ofDays(7);

    private RefreshCookie() {}

    public static void write(HttpServletResponse res, String raw) {
        res.addHeader(HttpHeaders.SET_COOKIE, bake(raw, MAX_AGE).toString());
    }

    public static void writeXsrf(HttpServletResponse res, String raw) {
        res.addHeader(HttpHeaders.SET_COOKIE, xsrf(raw, MAX_AGE).toString());
        res.setHeader("X-XSRF-TOKEN", raw);
    }

    public static void clear(HttpServletResponse res) {
        res.addHeader(HttpHeaders.SET_COOKIE, bake("", Duration.ZERO).toString());
        res.addHeader(HttpHeaders.SET_COOKIE, xsrf("", Duration.ZERO).toString());
    }

    public static String readXsrf(HttpServletRequest req) {
        return readNamed(req, XSRF);
    }

    public static String read(HttpServletRequest req) {
        return readNamed(req, NAME);
    }

    private static String readNamed(HttpServletRequest req, String name) {
        Cookie[] cookies = req.getCookies();
        if (cookies == null) return null;
        for (Cookie c : cookies) {
            if (name.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) {
                return c.getValue();
            }
        }
        return null;
    }

    private static ResponseCookie bake(String value, Duration age) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(true)
                .sameSite("None")
                .path(PATH)
                .maxAge(age)
                .build();
    }

    /** Readable by script on this origin so the SPA can echo it. Not a credential by itself. */
    private static ResponseCookie xsrf(String value, Duration age) {
        return ResponseCookie.from(XSRF, value)
                .httpOnly(false)
                .secure(true)
                .sameSite("None")
                .path(PATH)
                .maxAge(age)
                .build();
    }
}
