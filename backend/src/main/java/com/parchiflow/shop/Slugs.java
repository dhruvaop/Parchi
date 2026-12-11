package com.parchiflow.shop;

import com.parchiflow.web.ApiException;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

public final class Slugs {
    public static final Pattern VALID = Pattern.compile("^[a-z0-9][a-z0-9-]{2,48}[a-z0-9]$");
    private static final Set<String> RESERVED = Set.of("admin", "api", "login", "register", "public", "static", "assets", "health", "shop", "null", "undefined");
    private static final SecureRandom RNG = new SecureRandom();
    private static final String ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";

    private Slugs() {}

    /** Lowercase ASCII slug derived from a shop name; always matches VALID. */
    public static String slugify(String name) {
        String s = Normalizer.normalize(name == null ? "" : name, Normalizer.Form.NFKD)
                .replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (s.length() > 40) {
            s = s.substring(0, 40).replaceAll("-+$", "");
        }
        if (s.length() < 4) { // e.g. non-Latin names or very short ones
            s = (s.isEmpty() ? "shop" : s + "-shop");
            if (s.length() < 4) {
                s = s + "-" + randomSuffix(4);
            }
        }
        return s;
    }

    public static String withSuffix(String base) {
        String b = base.length() > 43 ? base.substring(0, 43).replaceAll("-+$", "") : base;
        return b + "-" + randomSuffix(4);
    }

    /** Validates a user-supplied slug (trim + lowercase first). */
    public static String validate(String raw) {
        String s = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!VALID.matcher(s).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "shopSlug: 4-50 chars; lowercase letters, digits and hyphens; must start and end with a letter or digit");
        }
        if (RESERVED.contains(s)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "shopSlug: this name is reserved");
        }
        return s;
    }

    private static String randomSuffix(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append(ALPHABET.charAt(RNG.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }
}
