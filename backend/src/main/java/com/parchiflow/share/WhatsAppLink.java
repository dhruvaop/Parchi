package com.parchiflow.share;

import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;

/**
 * wa.me click-to-chat links. RFC 3986 UTF-8 percent-encoding via UriUtils.encode (NOT encodeQueryParam, which leaves '+' raw):
 * space -> %20, newline -> %0A, '+' -> %2B, Indic scripts and ₹ as UTF-8 bytes. Host and scheme are fixed; the phone path segment
 * is digits only (validated Indian mobile) or omitted.
 */
public final class WhatsAppLink {
    public static final int MAX_TEXT_CHARS = 1500;
    private static final Pattern IN_MOBILE = Pattern.compile("^[6-9]\\d{9}$");

    private WhatsAppLink() {}

    /** Accepts 10-digit Indian mobile with optional +91 / 91 / 0 prefixes and separators; returns 91XXXXXXXXXX or null. */
    public static String normalizePhone(String raw) {
        if (raw == null) return null;
        String d = raw.replaceAll("[\\s\\-()+.]", "");
        if (!d.chars().allMatch(Character::isDigit)) return null;
        if (d.startsWith("0091")) d = d.substring(4);
        else if (d.length() == 12 && d.startsWith("91")) d = d.substring(2);
        else if (d.length() == 11 && d.startsWith("0")) d = d.substring(1);
        return IN_MOBILE.matcher(d).matches() ? "91" + d : null;
    }

    /** Caps text at MAX_TEXT_CHARS on a line boundary (adds a trailing "…" line when cut). Never splits a surrogate pair. */
    public static String cap(String text) {
        if (text == null) return "";
        if (text.length() <= MAX_TEXT_CHARS) return text;
        String suffix = "\n…";
        int limit = MAX_TEXT_CHARS - suffix.length();
        int cut = text.lastIndexOf('\n', limit);
        if (cut <= 0) {
            cut = limit;
            if (Character.isHighSurrogate(text.charAt(cut - 1))) cut--;
        }
        return text.substring(0, cut) + suffix;
    }

    public static String build(String phone, String text) {
        String p = normalizePhone(phone);
        return "https://wa.me/" + (p == null ? "" : p) + "?text=" + UriUtils.encode(cap(text), StandardCharsets.UTF_8);
    }
}
