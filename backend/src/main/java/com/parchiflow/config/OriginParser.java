package com.parchiflow.config;

import java.net.URI;
import java.util.Locale;

/** Strict parsing of the single allowed CORS origin: trimmed, http(s) scheme + host[:port], no wildcard/path/query. */
public final class OriginParser {
    private OriginParser() {}

    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("ALLOWED_ORIGIN must be set to one exact origin, e.g. http://localhost:5173");
        }
        String v = raw.trim();
        if (v.contains("*") || v.contains(",") || v.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c))) {
            throw new IllegalStateException("ALLOWED_ORIGIN must be a single exact origin (no wildcard, list or whitespace).");
        }
        URI uri;
        try {
            uri = new URI(v);
        } catch (Exception e) {
            throw new IllegalStateException("ALLOWED_ORIGIN is not a valid URL.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new IllegalStateException("ALLOWED_ORIGIN must start with http:// or https://");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !(uri.getPath() == null || uri.getPath().isEmpty() || uri.getPath().equals("/"))) {
            throw new IllegalStateException("ALLOWED_ORIGIN must be scheme://host[:port] only (no path, query, fragment or credentials).");
        }
        return scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
    }
}
