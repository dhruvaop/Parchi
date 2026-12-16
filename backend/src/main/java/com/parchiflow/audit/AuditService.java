package com.parchiflow.audit;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Append-only audit trail: this class exposes INSERT only. Never log passwords, tokens or raw identifiers in metadata.
 */
@Service
public class AuditService {

    public static final String AUTH_REGISTER = "AUTH_REGISTER";
    public static final String AUTH_LOGIN_SUCCESS = "AUTH_LOGIN_SUCCESS";
    public static final String AUTH_LOGIN_FAILED = "AUTH_LOGIN_FAILED";
    public static final String AUTH_LOCKOUT = "AUTH_LOCKOUT";
    public static final String SHOP_UPDATED = "SHOP_UPDATED";
    public static final String RATE_ITEM_CREATED = "RATE_ITEM_CREATED";
    public static final String RATE_ITEM_UPDATED = "RATE_ITEM_UPDATED";
    public static final String RATE_ITEM_DELETED = "RATE_ITEM_DELETED";
    public static final String PARCHI_SUBMITTED = "PARCHI_SUBMITTED";
    public static final String PARCHI_RECONCILED = "PARCHI_RECONCILED";
    public static final String PARCHI_FINALIZED = "PARCHI_FINALIZED";
    public static final String PARCHI_DELETED = "PARCHI_DELETED";
    public static final String PARCHI_CANCELLED = "PARCHI_CANCELLED";
    public static final String SHOP_UPI_CHANGED = "SHOP_UPI_CHANGED";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

    public AuditService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(String eventType, Long userId, Long shopId, String ip, Map<String, ?> metadata) {
        jdbc.update("INSERT INTO audit_logs (user_id, shop_id, event_type, ip_address, metadata_json) VALUES (?, ?, ?, ?, ?)",
                userId, shopId, eventType, truncate(ip, 45), json(metadata));
    }

    private String json(Map<String, ?> m) {
        if (m == null || m.isEmpty()) {
            return null;
        }
        try {
            return truncate(mapper.writeValueAsString(m), 1000);
        } catch (JsonProcessingException e) {
            return null;
        }
    }

    private static String truncate(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }
}
