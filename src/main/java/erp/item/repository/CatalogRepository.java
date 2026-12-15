package erp.item.repository;

import erp.item.dto.response.CatalogData.NamedEntry;
import erp.item.dto.response.CatalogData.PriceChange;
import erp.item.dto.response.CatalogData.UnitFactor;
import erp.item.exception.ItemError;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogRepository {
    private final JdbcClient jdbc;

    CatalogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<String> categoryPaths() {
        return jdbc.sql("""
                SELECT path FROM item_categories
                UNION SELECT category FROM items ORDER BY path
                """).query(String.class).list();
    }

    public void saveCategory(String path) {
        jdbc.sql("INSERT INTO item_categories (path) VALUES (?) ON CONFLICT DO NOTHING").param(path).update();
    }

    public List<NamedEntry> manufacturers() {
        return jdbc.sql("SELECT id, name FROM item_manufacturers ORDER BY name").query(NamedEntry.class).list();
    }

    public NamedEntry createManufacturer(String name) {
        return jdbc.sql("INSERT INTO item_manufacturers (name) VALUES (?) ON CONFLICT DO NOTHING RETURNING id, name")
                .param(name).query(NamedEntry.class).optional().orElseThrow(ItemError::duplicateName);
    }

    public List<NamedEntry> vehicleModels() {
        return jdbc.sql("SELECT id, name FROM item_vehicle_models ORDER BY name").query(NamedEntry.class).list();
    }

    public NamedEntry createVehicleModel(String name) {
        return jdbc.sql("INSERT INTO item_vehicle_models (name) VALUES (?) ON CONFLICT DO NOTHING RETURNING id, name")
                .param(name).query(NamedEntry.class).optional().orElseThrow(ItemError::duplicateName);
    }

    public record ItemUnit(long id, String unit) {}

    public ItemUnit findItem(String sku, boolean forUpdate) {
        String sql = "SELECT id, unit FROM items WHERE sku = ?" + (forUpdate ? " FOR UPDATE" : "");
        return jdbc.sql(sql).param(sku).query(ItemUnit.class).optional().orElseThrow(ItemError::missing);
    }

    public Optional<NamedEntry> manufacturer(long itemId) {
        return jdbc.sql("""
                SELECT m.id, m.name FROM item_manufacturers m
                JOIN item_manufacturer_links l ON l.manufacturer_id = m.id WHERE l.item_id = ?
                """).param(itemId).query(NamedEntry.class).optional();
    }

    public List<NamedEntry> compatibleModels(long itemId) {
        return jdbc.sql("""
                SELECT m.id, m.name FROM item_vehicle_models m
                JOIN item_vehicle_compatibility c ON c.model_id = m.id WHERE c.item_id = ? ORDER BY m.name
                """).param(itemId).query(NamedEntry.class).list();
    }

    public void replaceAssociations(long itemId, Long manufacturerId, Set<Long> models) {
        jdbc.sql("DELETE FROM item_manufacturer_links WHERE item_id = ?").param(itemId).update();
        if (manufacturerId != null) {
            int added = jdbc.sql("""
                    INSERT INTO item_manufacturer_links (item_id, manufacturer_id)
                    SELECT ?, id FROM item_manufacturers WHERE id = ?
                    """).params(itemId, manufacturerId).update();
            if (added == 0) {
                throw ItemError.unknownReference();
            }
        }
        jdbc.sql("DELETE FROM item_vehicle_compatibility WHERE item_id = ?").param(itemId).update();
        if (!models.isEmpty()) {
            int added = jdbc.sql("""
                    INSERT INTO item_vehicle_compatibility (item_id, model_id)
                    SELECT :itemId, id FROM item_vehicle_models WHERE id IN (:models)
                    """).param("itemId", itemId).param("models", models).update();
            if (added != models.size()) {
                throw ItemError.unknownReference();
            }
        }
    }

    public List<UnitFactor> unitFactors(long itemId) {
        return jdbc.sql("SELECT unit, base_quantity FROM item_unit_factors WHERE item_id = ? ORDER BY unit")
                .param(itemId).query(UnitFactor.class).list();
    }

    public void saveFactor(long itemId, String unit, BigDecimal quantity) {
        jdbc.sql("""
                INSERT INTO item_unit_factors (item_id, unit, base_quantity) VALUES (?, ?, ?)
                ON CONFLICT (item_id, unit) DO UPDATE SET base_quantity = excluded.base_quantity
                """).params(itemId, unit, quantity).update();
    }

    public List<PriceChange> priceHistory(long itemId, int page, int size, boolean includeAudit) {
        return jdbc.sql("""
                SELECT id, old_price, new_price, changed_at,
                       CASE WHEN ? THEN changed_by END AS changed_by,
                       CASE WHEN ? THEN reason END AS reason
                FROM item_price_history
                WHERE item_id = ? ORDER BY id DESC LIMIT ? OFFSET ?
                """).params(includeAudit, includeAudit, itemId, size, (long) page * size).query(PriceChange.class).list();
    }
}
