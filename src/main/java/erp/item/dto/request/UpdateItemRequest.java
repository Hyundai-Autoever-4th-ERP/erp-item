package erp.item.dto.request;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

@Schema(description = "한 개 이상의 변경 필드 필요. null 입력 불가.")
public class UpdateItemRequest {
    @JsonSetter(nulls = Nulls.FAIL)
    @Pattern(regexp = "(?s).*\\S.*")
    @Size(max = 100)
    public String name;

    @JsonSetter(nulls = Nulls.FAIL)
    @Pattern(regexp = "(?s).*\\S.*")
    @Schema(description = "슬래시로 구분한 분류 경로. 빈 구간과 각 구간의 앞뒤 공백은 허용하지 않습니다.")
    @Size(max = 500)
    public String category;

    @JsonSetter(nulls = Nulls.FAIL)
    @PositiveOrZero
    public Integer safetyStock;

    @JsonSetter(nulls = Nulls.FAIL)
    @PositiveOrZero
    public BigDecimal unitPrice;

    @Schema(description = "단가 변경 사유. unitPrice와 함께 선택 입력합니다.")
    @JsonSetter(nulls = Nulls.FAIL)
    @Size(max = 200)
    public String priceChangeReason;

    @JsonSetter(nulls = Nulls.FAIL)
    public Boolean active;

    public boolean empty() {
        return name == null && category == null && safetyStock == null && unitPrice == null && active == null;
    }
}
