package com.parchiflow.security;

import com.parchiflow.config.AppProperties;
import com.parchiflow.config.OriginParser;
import com.parchiflow.web.ErrorResponses;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Stage 0 security baseline (Bearer-only MVP, D3):
 * stateless, no cookies/sessions => CSRF protection not applicable to Bearer APIs (disabled deliberately),
 * exact-origin CORS, strict response headers, default-deny.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    static final String CSP = "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'";

    @Bean
    SecurityFilterChain filterChain(HttpSecurity http, JwtService jwtService, AuthUserResolver resolver,
                                    RateLimiter rateLimiter, AppProperties props) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable) // stateless Bearer API; no cookie auth (see Stage 1 for refresh-cookie decision)
            .cors(Customizer.withDefaults())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable)
            .requestCache(c -> c.disable())
            .headers(h -> h
                .contentTypeOptions(Customizer.withDefaults())                    // X-Content-Type-Options: nosniff
                .frameOptions(f -> f.deny())                                      // X-Frame-Options: DENY
                .referrerPolicy(r -> r.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER))
                .contentSecurityPolicy(c -> c.policyDirectives(CSP))
                .cacheControl(Customizer.withDefaults()))                         // no-store on API responses
            .authorizeHttpRequests(a -> {
                a.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll();
                // Exact endpoints only (no /api/public/** wildcard). Path variables match a single segment.
                a.requestMatchers(HttpMethod.GET, "/api/public/health").permitAll();
                a.requestMatchers(HttpMethod.POST, "/api/auth/register", "/api/auth/login").permitAll();
                a.requestMatchers(HttpMethod.GET, "/api/public/shops/{slug}").permitAll();
                a.requestMatchers(HttpMethod.POST, "/api/public/shops/{slug}/parchis").permitAll();
                a.requestMatchers(HttpMethod.POST, "/api/public/shops/{slug}/parchis/parse").permitAll();
                a.requestMatchers(HttpMethod.GET, "/api/public/parchis/{id}").permitAll();
                if (props.swagger() != null && props.swagger().enabled()) {
                    a.requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll();
                }
                a.requestMatchers("/api/shop/**", "/api/rate-card/**", "/api/parchis/**", "/api/udhaar/**").hasRole("SHOPKEEPER");
                a.requestMatchers("/api/**").authenticated();
                a.anyRequest().denyAll();
            })
            .exceptionHandling(e -> e
                .authenticationEntryPoint((req, res, ex) -> writeError(req, res, HttpStatus.UNAUTHORIZED, "Authentication required"))
                .accessDeniedHandler((req, res, ex) -> writeError(req, res, HttpStatus.FORBIDDEN, "Access denied")))
            .addFilterBefore(new JwtAuthFilter(jwtService, resolver), UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(new RateLimitFilter(rateLimiter, props), JwtAuthFilter.class)
            .addFilterBefore(new BodySizeLimitFilter(), RateLimitFilter.class); // 16 KB cap, before any body parsing
        return http.build();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties props) {
        CorsConfiguration cfg = new CorsConfiguration();
        cfg.setAllowedOrigins(List.of(OriginParser.normalize(props.cors().allowedOrigin()))); // exact origin only; never "*"
        cfg.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        cfg.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Parchi-Token", "Idempotency-Key"));
        cfg.setAllowCredentials(false); // Bearer header auth; no cookies
        cfg.setMaxAge(600L);
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        src.registerCorsConfiguration("/api/**", cfg);
        return src;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(12);
    }

    private void writeError(HttpServletRequest req, HttpServletResponse res, HttpStatus status, String message) throws IOException {
        ErrorResponses.write(req, res, status, message);
    }
}
