package erp.item.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

public final class CatalogData {
    private CatalogData() {}

    public record CategoryNode(String path, String parentPath, String name) {}

    public record NamedEntry(long id, String name) {}

    public record UnitFactor(String unit, BigDecimal baseQuantity) {}

    public record Detail(NamedEntry manufacturer, List<NamedEntry> vehicleModels,
                         String baseUnit, List<UnitFactor> unitFactors) {}

    public record Conversion(String fromUnit, String toUnit, BigDecimal quantity, BigDecimal convertedQuantity) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceChange(long id, BigDecimal oldPrice, BigDecimal newPrice, OffsetDateTime changedAt,
                              String changedBy, String reason) {}
}
