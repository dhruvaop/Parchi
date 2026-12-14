package com.parchiflow.security;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Looks up the user + their (single, solo-MVP) shop from the JWT `sub`. Only SHOPKEEPER accounts qualify. */
@Component
public class AuthUserResolver {

    private final JdbcTemplate jdbc;

    public AuthUserResolver(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<AuthUser> find(long userId) {
        List<AuthUser> rows = jdbc.query(
                "SELECT u.id, s.id AS shop_id, u.role FROM users u JOIN shops s ON s.owner_user_id = u.id "
                        + "WHERE u.id = ? AND u.role = 'SHOPKEEPER'",
                (rs, i) -> new AuthUser(rs.getLong("id"), rs.getLong("shop_id"), rs.getString("role")),
                userId);
        return rows.stream().findFirst();
    }
}
