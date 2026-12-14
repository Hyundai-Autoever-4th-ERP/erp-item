package erp.item.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreateItemRequest(
        @Schema(description = "쉼표(,)를 포함할 수 없습니다. 생략하면 서버가 고유 SKU를 생성합니다.")
        @Pattern(regexp = "[^,]*[^,\\s][^,]*") String sku,
        @NotBlank @Size(max = 100) String name,
        @NotBlank String category,
        @NotBlank String unit,
        @NotNull @PositiveOrZero Integer safetyStock,
        @NotNull @PositiveOrZero BigDecimal unitPrice,
        Boolean active
) {}
