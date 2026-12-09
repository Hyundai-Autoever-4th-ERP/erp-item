package erp.item.dto.request;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Set;

public final class CatalogRequests {
    private CatalogRequests() {}

    public record Category(@NotBlank @Size(max = 500) String path) {}

    public record Name(@NotBlank @Size(max = 100) String name) {}

    public record Associations(@Positive Long manufacturerId,
                               @NotNull @Size(max = 500) Set<@NotNull @Positive Long> vehicleModelIds) {}

    public record UnitFactor(@NotBlank @Size(max = 60) String unit,
                             @NotNull @Positive @Digits(integer = 16, fraction = 8) BigDecimal baseQuantity) {}
}
