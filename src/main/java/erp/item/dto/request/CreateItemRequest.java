package erp.item.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record CreateItemRequest(
        @Schema(description = "생략하면 고유 품번을 발급합니다. 앞뒤 공백, 쉼표, 슬래시, 역슬래시, 세미콜론, 퍼센트 기호, "
                + "ASCII 제어 문자는 허용하지 않습니다. 점 한 개 또는 두 개만으로 된 품번도 사용할 수 없습니다.")
        @Pattern(regexp = "^(?!\\.{1,2}$)[^,/\\\\;%\\x00-\\x1F\\x7F]+$") String sku,
        @NotBlank @Size(max = 100) String name,
        @Schema(description = "슬래시로 구분한 분류 경로. 빈 구간과 각 구간의 앞뒤 공백은 허용하지 않습니다.")
        @NotBlank @Size(max = 500) String category,
        @Schema(description = "기준 단위. 앞뒤 공백을 제거해 저장합니다.")
        @NotBlank String unit,
        @NotNull @PositiveOrZero Integer safetyStock,
        @NotNull @PositiveOrZero BigDecimal unitPrice,
        Boolean active
) {
    public CreateItemRequest {
        if (unit != null) {
            unit = unit.strip();
        }
    }
}
