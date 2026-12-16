package com.parchiflow.security;

import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** Looks up the account behind a JWT `sub`. Shopkeepers must own a shop. Customers must not be resolved as shopkeepers. */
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

    public Optional<CustomerPrincipal> findCustomer(long userId) {
        List<CustomerPrincipal> rows = jdbc.query(
                "SELECT id, role FROM users WHERE id = ? AND role = 'CUSTOMER'",
                (rs, i) -> new CustomerPrincipal(rs.getLong("id"), rs.getString("role")),
                userId);
        return rows.stream().findFirst();
    }
}
