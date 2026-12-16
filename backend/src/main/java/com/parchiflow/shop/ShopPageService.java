package com.parchiflow.shop;

import com.parchiflow.security.AuthUser;
import com.parchiflow.shop.ShopPageDtos.Layout;
import com.parchiflow.shop.ShopPageDtos.PublicBlock;
import com.parchiflow.shop.ShopPageDtos.Section;
import com.parchiflow.web.ApiException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** One template for every shop. Persists section keys, item ids and positions only. */
@Service
public class ShopPageService {
    static final List<String> SECTIONS = List.of("TODAYS_RATES", "POPULAR");
    static final int MAX_ITEMS = 24;

    private final JdbcTemplate jdbc;

    public ShopPageService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Layout mine(AuthUser me) {
        return new Layout(read(me.shopId()));
    }

    @Transactional
    public Layout replace(AuthUser me, Layout body) {
        if (body.sections().size() != SECTIONS.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "sections: include TODAYS_RATES and POPULAR");
        }
        Set<String> seen = new HashSet<>();
        int total = 0;
        List<Object[]> rows = new ArrayList<>();
        for (int s = 0; s < body.sections().size(); s++) {
            Section section = body.sections().get(s);
            String key = section.key().trim().toUpperCase(Locale.ROOT);
            if (!SECTIONS.contains(key) || !seen.add(key)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "sections.key: must be TODAYS_RATES or POPULAR");
            }
            Set<Long> ids = new HashSet<>();
            int pos = 0;
            for (Long itemId : section.itemIds()) {
                if (!ids.add(itemId)) throw new ApiException(HttpStatus.BAD_REQUEST, "itemIds: duplicate " + itemId);
                total++;
                if (total > MAX_ITEMS) throw new ApiException(HttpStatus.BAD_REQUEST, "itemIds: at most 24 items");
                Integer owned = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM rate_card_items WHERE id = ? AND shop_id = ? AND active = TRUE",
                        Integer.class, itemId, me.shopId());
                if (owned == null || owned == 0) {
                    throw new ApiException(HttpStatus.BAD_REQUEST, "itemIds: " + itemId + " is not on this shop's rate card");
                }
                rows.add(new Object[] {me.shopId(), key, section.enabled(), itemId, pos++});
            }
            if (section.itemIds().isEmpty()) {
                rows.add(new Object[] {me.shopId(), key, section.enabled(), null, 0});
            }
        }
        jdbc.update("DELETE FROM shop_page_layout WHERE shop_id = ?", me.shopId());
        jdbc.batchUpdate("INSERT INTO shop_page_layout (shop_id, section_key, enabled, rate_card_item_id, position) VALUES (?, ?, ?, ?, ?)", rows);
        return mine(me);
    }

    public List<PublicBlock> published(String slug) {
        List<Long> ids = jdbc.query("SELECT id FROM shops WHERE shop_slug = ?", (rs, i) -> rs.getLong(1), slug == null ? "" : slug.toLowerCase(Locale.ROOT));
        if (ids.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "Shop not found");
        return read(ids.get(0)).stream().map(s -> new PublicBlock(s.key(), s.enabled(), s.itemIds())).toList();
    }

    private List<Section> read(long shopId) {
        record Row(String key, boolean enabled, Long itemId, int position) {}
        List<Row> rows = jdbc.query(
                "SELECT section_key, enabled, rate_card_item_id, position FROM shop_page_layout WHERE shop_id = ? ORDER BY position, id",
                (rs, i) -> new Row(rs.getString(1), rs.getBoolean(2), (Long) rs.getObject(3), rs.getInt(4)), shopId);
        Map<String, Section> byKey = new LinkedHashMap<>();
        for (String key : SECTIONS) byKey.put(key, new Section(key, true, new ArrayList<>()));
        for (Row row : rows) {
            Section current = byKey.getOrDefault(row.key(), new Section(row.key(), row.enabled(), new ArrayList<>()));
            List<Long> items = new ArrayList<>(current.itemIds());
            if (row.itemId() != null) items.add(row.itemId());
            byKey.put(row.key(), new Section(row.key(), row.enabled(), items));
        }
        return new ArrayList<>(byKey.values());
    }
}
