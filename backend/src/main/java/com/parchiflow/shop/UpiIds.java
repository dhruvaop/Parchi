package com.parchiflow.shop;

import com.parchiflow.web.ApiException;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/** Optional display-only UPI VPA. Never a payment instruction the server executes. */
public final class UpiIds {
    private static final Pattern UPI = Pattern.compile("^[a-zA-Z0-9._-]{2,256}@[a-zA-Z][a-zA-Z0-9.-]{1,63}$");

    private UpiIds() {}

    /** Blank clears the value. Anything else must look like a VPA and fit the column. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String v = raw.trim();
        if (!UPI.matcher(v).matches()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "upiId: enter a UPI ID like name@bank");
        }
        return v;
    }
}
