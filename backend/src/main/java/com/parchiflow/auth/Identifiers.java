package com.parchiflow.auth;

import com.parchiflow.web.ApiException;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Normalisation + validation of phone / email inputs. */
public final class Identifiers {
    private static final Pattern IN_MOBILE = Pattern.compile("^[6-9][0-9]{9}$");
    // Pragmatic email check (no regex backtracking hazards): one @, dotted domain, sane length, no spaces.
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$");

    private Identifiers() {}

    /** @return 10-digit national number, or null if blank. @throws ApiException 400 if invalid */
    public static String phoneOrNull(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String p = canonicalPhone(raw);
        if (p == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST, field + ": must be a 10-digit Indian mobile number");
        }
        return p;
    }

    /** @return 10-digit national number or null if not a valid Indian mobile (accepts +91 / 91 / 0 prefixes, spaces, dashes). */
    public static String canonicalPhone(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.trim().replaceAll("[\\s-]", "");
        if (s.startsWith("+91")) {
            s = s.substring(3);
        } else if (s.length() == 12 && s.startsWith("91")) {
            s = s.substring(2);
        } else if (s.length() == 11 && s.startsWith("0")) {
            s = s.substring(1);
        }
        return IN_MOBILE.matcher(s).matches() ? s : null;
    }

    public static String emailOrNull(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String e = raw.trim().toLowerCase(Locale.ROOT);
        if (e.length() > 160 || !EMAIL.matcher(e).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "email: must be a valid email address");
        }
        return e;
    }

    public static String canonicalEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String e = raw.trim().toLowerCase(Locale.ROOT);
        return e.length() <= 160 && EMAIL.matcher(e).matches() ? e : null;
    }
}
