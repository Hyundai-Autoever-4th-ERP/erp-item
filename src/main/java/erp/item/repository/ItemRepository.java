package erp.item.repository;

import erp.item.domain.Item;
import erp.item.dto.request.CreateItemRequest;
import erp.item.dto.request.UpdateItemRequest;
import erp.item.dto.response.ItemPage;
import erp.item.exception.ItemError;
import java.math.BigDecimal;
import java.sql.Types;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class ItemRepository {
    private static final String COLUMNS = "id, sku, name, category, unit, safety_stock, unit_price, active";
    private static final Pattern TRIGRAM = Pattern.compile("[\\p{L}\\p{N}]{3}");

    private final JdbcClient jdbc;
    private volatile boolean indexedSearch;

    ItemRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @EventListener(ApplicationReadyEvent.class)
    void checkSearchIndexes() {
        // 선택 설치한 두 인덱스가 모두 유효할 때만 부분 검색에서 LIKE를 쓴다.
        indexedSearch = jdbc.sql("""
                SELECT count(*) = 2 FROM pg_index
                WHERE indrelid = to_regclass('items') AND indisvalid
                  AND indexrelid IN (to_regclass('items_sku_trgm_idx'), to_regclass('items_name_trgm_idx'))
                """).query(Boolean.class).single();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ItemPage list(String q, String category, boolean includeDescendants, Boolean active,
            int page, int size, List<String> skus) {
        List<String> conditions = new ArrayList<>();
        Map<String, Object> parameters = new HashMap<>();
        if (indexedSearch && TRIGRAM.matcher(q).find()) {
            conditions.add("(lower(sku) LIKE lower(:q) ESCAPE '!' OR lower(name) LIKE lower(:q) ESCAPE '!')");
            // 검색어의 %, _, !도 사용자가 입력한 문자 그대로 비교한다.
            parameters.put("q", "%" + q.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
        } else if (!q.isEmpty()) {
            conditions.add("(strpos(lower(sku), lower(:q)) > 0 OR strpos(lower(name), lower(:q)) > 0)");
            parameters.put("q", q);
        }
        if (category != null) {
            conditions.add(includeDescendants
                    ? "(category = :category OR starts_with(category, :category || '/'))" : "category = :category");
            parameters.put("category", category);
        }
        if (active != null) {
            conditions.add("active = :active");
            parameters.put("active", active);
        }
        if (!skus.isEmpty()) {
            conditions.add("sku IN (:skus)");
            parameters.put("skus", skus);
        }

        if (page == 0 && conditions.isEmpty()) {
            return firstPage(size);
        }

        String filter = " FROM items" + (conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions));
        String sql = "SELECT " + COLUMNS + filter + " ORDER BY sku LIMIT :size OFFSET :offset";
        List<Item> items = jdbc.sql(sql)
                .params(parameters)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(Item.class)
                .list();
        // 첫 페이지가 전부이거나 요청한 고유 품번 수가 한 페이지 이내면 전체 건수를 이미 안다.
        boolean allReturned = page == 0 && (items.size() < size || (!skus.isEmpty() && skus.size() <= size));
        long count = allReturned ? items.size()
                : jdbc.sql("SELECT count(*)" + filter).params(parameters).query(Long.class).single();
        return new ItemPage(items, page, size, count, Math.ceilDiv(count, size));
    }

    // 첫 페이지에 행이 없으면 전체 건수도 0이다. 이후 페이지는 이 조건이 성립하지 않는다.
    private ItemPage firstPage(int size) {
        String sql = "SELECT " + COLUMNS
                + ", (SELECT count(*) FROM items) AS total FROM items ORDER BY sku LIMIT :size";
        List<CountedItem> rows = jdbc.sql(sql).param("size", size)
                .query((rs, row) -> new CountedItem(
                        new Item(rs.getLong("id"), rs.getString("sku"), rs.getString("name"),
                                rs.getString("category"), rs.getString("unit"), rs.getInt("safety_stock"),
                                rs.getBigDecimal("unit_price"), rs.getBoolean("active")),
                        rs.getLong("total")))
                .list();
        long count = rows.isEmpty() ? 0 : rows.getFirst().total();
        return new ItemPage(rows.stream().map(CountedItem::item).toList(), 0, size, count, Math.ceilDiv(count, size));
    }

    private record CountedItem(Item item, long total) {}

    public Item get(String sku) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM items WHERE sku = :sku")
                .param("sku", sku)
                .query(Item.class)
                .optional()
                .orElseThrow(ItemError::missing);
    }

    public Item create(CreateItemRequest input) {
        if (input.sku() != null) {
            return insert(input, input.sku()).orElseThrow(ItemError::duplicate);
        }

        Optional<Item> created;
        do {
            String sku = "SKU" + UUID.randomUUID().toString().replace("-", "");
            created = insert(input, sku);
        } while (created.isEmpty());
        return created.get();
    }

    private Optional<Item> insert(CreateItemRequest input, String sku) {
        return jdbc.sql("""
                INSERT INTO items (sku, name, category, unit, safety_stock, unit_price, active)
                VALUES (:sku, :name, :category, :unit, :safetyStock, :unitPrice, :active)
                ON CONFLICT (sku) DO NOTHING RETURNING
                """ + COLUMNS)
                .param("sku", sku)
                .param("name", input.name())
                .param("category", input.category())
                .param("unit", input.unit())
                .param("safetyStock", input.safetyStock())
                .param("unitPrice", input.unitPrice())
                .param("active", !Boolean.FALSE.equals(input.active()))
                .query(Item.class)
                .optional();
    }

    @Transactional
    public Item update(String sku, UpdateItemRequest input, String employeeNumber) {
        BigDecimal previousPrice = null;
        if (input.unitPrice != null) {
            previousPrice = jdbc.sql("SELECT unit_price FROM items WHERE sku = ? FOR UPDATE")
                    .param(sku).query(BigDecimal.class).optional().orElseThrow(ItemError::missing);
        }
        Item updated = jdbc.sql("""
                UPDATE items SET name = coalesce(:name, name), category = coalesce(:category, category),
                    unit_price = coalesce(:unitPrice, unit_price), safety_stock = coalesce(:safetyStock, safety_stock),
                    active = coalesce(:active, active)
                WHERE sku = :sku RETURNING
                """ + COLUMNS)
                .param("sku", sku)
                .param("name", input.name, Types.VARCHAR)
                .param("category", input.category, Types.VARCHAR)
                .param("active", input.active, Types.BOOLEAN)
                .param("unitPrice", input.unitPrice, Types.NUMERIC)
                .param("safetyStock", input.safetyStock, Types.INTEGER)
                .query(Item.class)
                .optional()
                .orElseThrow(ItemError::missing);
        if (previousPrice != null && previousPrice.compareTo(updated.unitPrice()) != 0) {
            jdbc.sql("""
                    INSERT INTO item_price_history (item_id, old_price, new_price, changed_by, reason)
                    VALUES (?, ?, ?, ?, ?)
                    """)
                    .params(updated.id(), previousPrice, updated.unitPrice(), employeeNumber, input.priceChangeReason)
                    .update();
        }
        return updated;
    }
}
