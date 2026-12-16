package com.parchiflow.security;

import com.parchiflow.auth.RefreshCookie;
import com.parchiflow.config.AppProperties;
import com.parchiflow.config.OriginParser;
import com.parchiflow.web.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Cookie routes need both an Origin/Referer match against ALLOWED_ORIGIN and a double-submit token.
 * SameSite=None is required for the Vercel SPA to call Render, so the cookie would otherwise be sent cross-site.
 */
public class CsrfOriginFilter extends OncePerRequestFilter {
    static final String HEADER = "X-XSRF-TOKEN";
    private static final Set<String> COOKIE_ROUTES = Set.of("/api/auth/refresh", "/api/auth/logout");

    private final String allowedOrigin;

    public CsrfOriginFilter(AppProperties props) {
        this.allowedOrigin = OriginParser.normalize(props.cors().allowedOrigin());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        if (!"POST".equals(req.getMethod())) return true;
        return !COOKIE_ROUTES.contains(RateLimitFilter.normalizedPath(req));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        if (!originAllowed(req) || !doubleSubmit(req)) {
            ErrorResponses.write(req, res, HttpStatus.FORBIDDEN, "Origin not allowed");
            return;
        }
        chain.doFilter(req, res);
    }

    static boolean originAllowed(HttpServletRequest req, String allowed) {
        String origin = req.getHeader("Origin");
        if (origin != null) {
            if ("null".equalsIgnoreCase(origin.trim())) return false;
            return matches(origin, allowed);
        }
        String referer = req.getHeader("Referer");
        if (referer == null || referer.isBlank()) return false;
        try {
            URI uri = new URI(referer.trim());
            if (uri.getScheme() == null || uri.getHost() == null) return false;
            String fromReferer = uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
            return matches(fromReferer, allowed);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean originAllowed(HttpServletRequest req) {
        return originAllowed(req, allowedOrigin);
    }

    private static boolean matches(String raw, String allowed) {
        try {
            return allowed.equals(OriginParser.normalize(raw));
        } catch (IllegalStateException e) {
            return false;
        }
    }

    /** Header must equal the XSRF cookie. Comparison does not stop at the first mismatch. */
    static boolean doubleSubmit(HttpServletRequest req) {
        String header = req.getHeader(HEADER);
        String cookie = RefreshCookie.readXsrf(req);
        if (header == null || cookie == null || header.isBlank() || cookie.isBlank()) return false;
        return MessageDigest.isEqual(header.getBytes(StandardCharsets.UTF_8), cookie.getBytes(StandardCharsets.UTF_8));
    }
}
