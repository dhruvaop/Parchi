package com.parchiflow.security;

import com.parchiflow.config.AppProperties;
import com.parchiflow.web.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rate limits (TCP peer address only: X-Forwarded-For is client-controlled and NOT trusted):
 *  - POST /api/auth/register, /api/auth/login, customer register/login, and /api/auth/refresh: per IP per endpoint.
 *  - POST /api/public/shops/{slug}/parchis: per IP and per shop.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> AUTH = Set.of(
            "/api/auth/register", "/api/auth/login", "/api/auth/refresh",
            "/api/auth/customer/register", "/api/auth/customer/login");
    private static final Pattern PUBLIC_PARCHI = Pattern.compile("^/api/public/shops/([A-Za-z0-9-]{1,60})/parchis(/parse)?$");

    private final RateLimiter limiter;
    private final int publicIpLimit;
    private final int publicShopLimit;

    public RateLimitFilter(RateLimiter limiter, AppProperties props) {
        this.limiter = limiter;
        this.publicIpLimit = props.rateLimit() != null ? props.rateLimit().publicIp() : 20;
        this.publicShopLimit = props.rateLimit() != null ? props.rateLimit().publicShop() : 60;
    }

    /**
     * Decoded, normalised path. getRequestURI() keeps percent-encoding (e.g. /api/auth/log%69n), which the dispatcher
     * later decodes to the real handler, so matching on it would let encoded paths skip the limiter. Servlet path +
     * path info are decoded by the container and are what Spring MVC routes on.
     */
    static String normalizedPath(HttpServletRequest req) {
        String sp = req.getServletPath();
        String pi = req.getPathInfo();
        String p = (sp == null ? "" : sp) + (pi == null ? "" : pi);
        if (p.isEmpty()) {
            p = "/";
        }
        // Drop matrix parameters (";...") per segment and collapse duplicate slashes.
        StringBuilder sb = new StringBuilder(p.length());
        boolean skip = false;
        for (int i = 0; i < p.length(); i++) {
            char c = p.charAt(i);
            if (c == '/') {
                skip = false;
                if (sb.length() > 0 && sb.charAt(sb.length() - 1) == '/') {
                    continue;
                }
            } else if (c == ';') {
                skip = true;
            }
            if (!skip) {
                sb.append(c);
            }
        }
        while (sb.length() > 1 && sb.charAt(sb.length() - 1) == '/') {
            sb.setLength(sb.length() - 1);
        }
        return sb.toString();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        if (!"POST".equals(req.getMethod())) {
            return true;
        }
        String uri = normalizedPath(req);
        return !AUTH.contains(uri) && !PUBLIC_PARCHI.matcher(uri).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String uri = normalizedPath(req);
        long retryAfter;
        Matcher m = PUBLIC_PARCHI.matcher(uri);
        if (m.matches()) {
            String kind = m.group(2) == null ? "public-parchi" : "public-parse";   // submit and parse have separate buckets
            retryAfter = limiter.tryAcquire(req.getRemoteAddr() + "|" + kind, publicIpLimit);
            if (retryAfter == 0) {
                retryAfter = limiter.tryAcquire(kind + "|shop|" + m.group(1).toLowerCase(Locale.ROOT), publicShopLimit);
            }
        } else {
            retryAfter = limiter.tryAcquire(req.getRemoteAddr() + "|" + uri);
        }
        if (retryAfter > 0) {
            res.setHeader("Retry-After", Long.toString(retryAfter));
            ErrorResponses.write(req, res, HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Please try again later.");
            return;
        }
        chain.doFilter(req, res);
    }
}
