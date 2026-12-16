package com.parchiflow.shop;

import com.parchiflow.audit.AuditService;
import com.parchiflow.auth.AuthDtos.ShopDto;
import com.parchiflow.auth.Identifiers;
import com.parchiflow.security.AuthUser;
import com.parchiflow.shop.ShopDtos.UpdateShopRequest;
import com.parchiflow.web.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShopService {

    public static final Set<String> LANGUAGES = Set.of("en", "hi", "bn", "gu", "mr", "ta", "te", "kn", "ml", "pa", "or", "as");

    public static final RowMapper<ShopDto> MAPPER = (rs, i) -> new ShopDto(
            rs.getLong("id"), rs.getString("shop_name"), rs.getString("shop_slug"),
            rs.getString("whatsapp_number"), rs.getString("address"), rs.getString("default_language"), rs.getString("upi_id"),
            rs.getString("round_off_mode"), rs.getBigDecimal("variance_threshold_pct"));

    public static final String SELECT = "SELECT id, shop_name, shop_slug, whatsapp_number, address, default_language, upi_id, round_off_mode, variance_threshold_pct FROM shops ";

    private final JdbcTemplate jdbc;
    private final AuditService audit;

    public ShopService(JdbcTemplate jdbc, AuditService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    /** Always scoped by BOTH the shop id and owner resolved from the JWT->DB principal (IDOR-safe). */
    public ShopDto getMine(AuthUser me) {
        List<ShopDto> rows = jdbc.query(SELECT + "WHERE id = ? AND owner_user_id = ?", MAPPER, me.shopId(), me.userId());
        if (rows.isEmpty()) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Shop not found");
        }
        return rows.get(0);
    }

    @Transactional
    public ShopDto updateMine(AuthUser me, UpdateShopRequest r, String ip) {
        ShopDto before = getMine(me);
        String slug = Slugs.validate(r.shopSlug());
        String wa = Identifiers.phoneOrNull(r.whatsappPhone(), "whatsappPhone");
        String lang = r.defaultLanguage().trim();
        if (!LANGUAGES.contains(lang)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "defaultLanguage: unsupported language");
        }
        String name = r.shopName().trim();
        if (name.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "shopName: must not be blank");
        }
        String address = r.address() == null || r.address().isBlank() ? null : r.address().trim();
        String upi = UpiIds.normalize(r.upiId());
        String round = r.roundOffMode() == null || r.roundOffMode().isBlank() ? null : r.roundOffMode().trim();
        java.math.BigDecimal variance = r.varianceThresholdPct();

        Integer taken = jdbc.queryForObject("SELECT COUNT(*) FROM shops WHERE shop_slug = ? AND id <> ?", Integer.class, slug, me.shopId());
        if (taken != null && taken > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "That shop link is already taken");
        }
        jdbc.update("UPDATE shops SET shop_name = ?, shop_slug = ?, whatsapp_number = ?, address = ?, default_language = ?, upi_id = ?, "
                        + "round_off_mode = COALESCE(?, round_off_mode), variance_threshold_pct = COALESCE(?, variance_threshold_pct) "
                        + "WHERE id = ? AND owner_user_id = ?",
                name, slug, wa, address, lang, upi, round, variance, me.shopId(), me.userId());

        List<String> changed = new ArrayList<>();
        if (!name.equals(before.shopName())) changed.add("shopName");
        if (!slug.equals(before.shopSlug())) changed.add("shopSlug");
        if (!java.util.Objects.equals(wa, before.whatsappPhone())) changed.add("whatsappPhone");
        if (!java.util.Objects.equals(address, before.address())) changed.add("address");
        if (!lang.equals(before.defaultLanguage())) changed.add("defaultLanguage");
        if (round != null && !round.equals(before.roundOffMode())) changed.add("roundOffMode");
        if (variance != null && variance.compareTo(before.varianceThresholdPct()) != 0) changed.add("varianceThresholdPct");
        if (!java.util.Objects.equals(upi, before.upiId())) {
            changed.add("upiId");
            audit.log(AuditService.SHOP_UPI_CHANGED, me.userId(), me.shopId(), ip,
                    Map.of("old", maskUpi(before.upiId()), "new", maskUpi(upi)));
        }
        audit.log(AuditService.SHOP_UPDATED, me.userId(), me.shopId(), ip, Map.of("changed", changed));
        return getMine(me);
    }

    static String maskUpi(String upi) {
        if (upi == null || upi.isBlank()) return "";
        int at = upi.indexOf('@');
        if (at < 2) return "***";
        return upi.substring(0, 2) + "***" + upi.substring(at);
    }
}
