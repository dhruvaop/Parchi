package com.parchiflow.security;

import com.parchiflow.web.ErrorResponses;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Per-IP limit on POST /api/auth/register and /api/auth/login. Uses the TCP peer address only: X-Forwarded-For is
 * client-controlled and is NOT trusted (configure a trusted proxy header strategy before deploying behind a proxy).
 */
public class RateLimitFilter extends OncePerRequestFilter {

    private static final Set<String> LIMITED = Set.of("/api/auth/register", "/api/auth/login");

    private final RateLimiter limiter;

    public RateLimitFilter(RateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !"POST".equals(req.getMethod()) || !LIMITED.contains(req.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        long retryAfter = limiter.tryAcquire(req.getRemoteAddr() + "|" + req.getRequestURI());
        if (retryAfter > 0) {
            res.setHeader("Retry-After", Long.toString(retryAfter));
            ErrorResponses.write(req, res, HttpStatus.TOO_MANY_REQUESTS, "Too many requests. Please try again later.");
            return;
        }
        chain.doFilter(req, res);
    }
}
