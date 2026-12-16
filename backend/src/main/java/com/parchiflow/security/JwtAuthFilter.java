package com.parchiflow.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Reads `Authorization: Bearer <jwt>`, validates it strictly, then resolves user + shopId from the DB via `sub`.
 * Any failure => request continues unauthenticated (=> 401 on protected routes).
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final AuthUserResolver resolver;

    public JwtAuthFilter(JwtService jwtService, AuthUserResolver resolver) {
        this.jwtService = jwtService;
        this.resolver = resolver;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ") && header.length() < 2048) {
            try {
                Claims c = jwtService.parse(header.substring(7).trim());
                long userId = jwtService.validatedUserId(c);
                String role = String.valueOf(c.get("role"));
                if ("CUSTOMER".equals(role)) {
                    Optional<CustomerPrincipal> customer = resolver.findCustomer(userId);
                    customer.ifPresent(p -> SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(p, null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER")))));
                } else {
                    Optional<AuthUser> user = resolver.find(userId);
                    user.ifPresent(p -> SecurityContextHolder.getContext().setAuthentication(
                            new UsernamePasswordAuthenticationToken(p, null, List.of(new SimpleGrantedAuthority("ROLE_" + p.role())))));
                }
            } catch (JwtException | IllegalArgumentException ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        chain.doFilter(req, res);
    }
}
