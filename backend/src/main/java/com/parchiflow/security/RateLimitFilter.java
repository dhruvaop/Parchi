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
 *  - POST /api/auth/register, /api/auth/login: per IP per endpoint.
 *  - POST /api/public/shops/{slug}/parchis: per IP and per shop.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> AUTH = Set.of("/api/auth/register", "/api/auth/login");
    private static final Pattern PUBLIC_PARCHI = Pattern.compile("^/api/public/shops/([A-Za-z0-9-]{1,60})/parchis$");

    private final RateLimiter limiter;
    private final int publicIpLimit;
    private final int publicShopLimit;

    public RateLimitFilter(RateLimiter limiter, AppProperties props) {
        this.limiter = limiter;
        this.publicIpLimit = props.rateLimit() != null ? props.rateLimit().publicIp() : 20;
        this.publicShopLimit = props.rateLimit() != null ? props.rateLimit().publicShop() : 60;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        if (!"POST".equals(req.getMethod())) {
            return true;
        }
        String uri = req.getRequestURI();
        return !AUTH.contains(uri) && !PUBLIC_PARCHI.matcher(uri).matches();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String uri = req.getRequestURI();
        long retryAfter;
        Matcher m = PUBLIC_PARCHI.matcher(uri);
        if (m.matches()) {
            retryAfter = limiter.tryAcquire(req.getRemoteAddr() + "|public-parchi", publicIpLimit);
            if (retryAfter == 0) {
                retryAfter = limiter.tryAcquire("shop|" + m.group(1).toLowerCase(Locale.ROOT), publicShopLimit);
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
