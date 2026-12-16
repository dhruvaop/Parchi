package com.parchiflow.auth;

import com.parchiflow.audit.AuditService;
import com.parchiflow.auth.AuthDtos.CustomerAuthResponse;
import com.parchiflow.auth.AuthDtos.CustomerLoginRequest;
import com.parchiflow.auth.AuthDtos.CustomerParchi;
import com.parchiflow.auth.AuthDtos.CustomerRegisterRequest;
import com.parchiflow.auth.AuthDtos.UserDto;
import com.parchiflow.security.CustomerPrincipal;
import com.parchiflow.security.JwtService;
import com.parchiflow.web.ApiException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Customer accounts share the users table (role CUSTOMER) because parchi_orders.customer_user_id already references users. */
@Service
public class CustomerService {
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final AuditService audit;
    private final AuthService auth;

    public CustomerService(JdbcTemplate jdbc, PasswordEncoder encoder, JwtService jwt, AuditService audit, AuthService auth) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.jwt = jwt;
        this.audit = audit;
        this.auth = auth;
    }

    @Transactional
    public CustomerAuthResponse register(CustomerRegisterRequest r, String ip) {
        String phone = Identifiers.phoneOrNull(r.phone(), "phone");
        if (phone == null) throw new ApiException(HttpStatus.BAD_REQUEST, "phone: must be a 10-digit Indian mobile number");
        if (r.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "password: too long (max 72 bytes)");
        }
        String name = r.name().trim();
        if (name.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "name: must not be blank");
        Integer taken = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE phone = ?", Integer.class, phone);
        if (taken != null && taken > 0) throw new ApiException(HttpStatus.CONFLICT, "An account with these details already exists");
        String hash = encoder.encode(r.password());
        long id = auth.insertUser(name, phone, hash, "CUSTOMER");
        audit.log(AuditService.AUTH_REGISTER, id, null, ip, Map.of("via", "phone", "role", "CUSTOMER"));
        return new CustomerAuthResponse(jwt.issue(id, "CUSTOMER"), jwt.ttlSeconds(), new UserDto(id, name, phone, null, "CUSTOMER"));
    }

    public CustomerAuthResponse login(CustomerLoginRequest r, String ip) {
        String phone = Identifiers.canonicalPhone(r.phone());
        boolean tooLong = r.password().getBytes(StandardCharsets.UTF_8).length > 72;
        return auth.loginRole(phone, tooLong ? null : r.password(), "CUSTOMER", ip);
    }

    public List<CustomerParchi> myParchis(CustomerPrincipal me) {
        return jdbc.query(
                "SELECT o.id, s.shop_name, s.shop_slug, o.status, o.estimated_subtotal, o.final_payable, o.created_at "
                        + "FROM parchi_orders o JOIN shops s ON s.id = o.shop_id "
                        + "WHERE o.customer_user_id = ? AND o.deleted_at IS NULL ORDER BY o.created_at DESC, o.id DESC LIMIT 100",
                (rs, i) -> new CustomerParchi(rs.getLong("id"), rs.getString("shop_name"), rs.getString("shop_slug"),
                        rs.getString("status"), rs.getBigDecimal("estimated_subtotal"), rs.getBigDecimal("final_payable"),
                        rs.getObject("created_at", OffsetDateTime.class)),
                me.userId());
    }
}
