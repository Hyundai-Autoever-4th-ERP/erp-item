package erp.item.controller.docs;

import erp.item.dto.request.CatalogRequests;
import erp.item.dto.response.ApiResult;
import erp.item.dto.response.CatalogData.CategoryNode;
import erp.item.dto.response.CatalogData.Conversion;
import erp.item.dto.response.CatalogData.Detail;
import erp.item.dto.response.CatalogData.NamedEntry;
import erp.item.dto.response.CatalogData.PriceChange;
import erp.item.dto.response.CatalogData.UnitFactor;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;

@RequestMapping(value = "/api/v1/items", produces = "application/json")
@Tag(name = "부품 기준정보")
@SecurityRequirement(name = "bearerAuth")
public interface ItemCatalogApi {
    @GetMapping("/catalog/categories")
    @Operation(summary = "분류 트리 조회", description = "path와 parentPath로 연결합니다. 루트의 parentPath는 null입니다.")
    ApiResult<List<CategoryNode>> categories();

    @PutMapping("/catalog/categories")
    @Operation(summary = "분류 경로 등록", description = "예: 엔진/오일/합성유. 상위 분류도 함께 표시됩니다.")
    ApiResult<CategoryNode> saveCategory(@Valid @RequestBody CatalogRequests.Category input);

    @GetMapping("/catalog/manufacturers")
    @Operation(summary = "제조사 목록 조회")
    ApiResult<List<NamedEntry>> manufacturers();

    @PostMapping("/catalog/manufacturers")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "제조사 등록")
    ApiResult<NamedEntry> createManufacturer(@Valid @RequestBody CatalogRequests.Name input);

    @GetMapping("/catalog/vehicle-models")
    @Operation(summary = "차종 목록 조회")
    ApiResult<List<NamedEntry>> vehicleModels();

    @PostMapping("/catalog/vehicle-models")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "차종 등록")
    ApiResult<NamedEntry> createVehicleModel(@Valid @RequestBody CatalogRequests.Name input);

    @GetMapping("/{sku}/catalog-details")
    @Operation(summary = "부품의 제조사·호환 차종·기준 단위·환산 계수 조회")
    ApiResult<Detail> detail(@PathVariable String sku);

    @PutMapping("/{sku}/catalog-details")
    @Operation(summary = "부품의 제조사·호환 차종 전체 교체",
            description = "제조사를 해제할 때는 null, 호환 차종을 모두 해제할 때는 빈 배열을 보냅니다.")
    ApiResult<Detail> replaceAssociations(@PathVariable String sku, @Valid @RequestBody CatalogRequests.Associations input);

    @PutMapping("/{sku}/unit-conversions")
    @Operation(summary = "부품별 단위 등록·수정", description = "추가 단위 1에 해당하는 기준 단위 수량을 입력합니다.")
    ApiResult<UnitFactor> saveFactor(@PathVariable String sku, @Valid @RequestBody CatalogRequests.UnitFactor input);

    @GetMapping("/{sku}/unit-conversions")
    @Operation(summary = "수량 단위 변환", description = "SKU에 등록된 단위 사이에서 환산하며 소수점 8자리로 반올림합니다.")
    ApiResult<Conversion> convert(@PathVariable String sku, @NotBlank @RequestParam String from,
            @NotBlank @RequestParam String to, @PositiveOrZero @Digits(integer = 16, fraction = 8) @RequestParam BigDecimal quantity);

    @GetMapping("/{sku}/price-history")
    @Operation(summary = "단가 변경 이력 최신순 조회",
            description = "변경자 사번과 사유는 본사 담당자·본사 관리자·관리자에게만 표시합니다. 기록되지 않은 필드는 생략합니다.")
    ApiResult<List<PriceChange>> priceHistory(@PathVariable String sku, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @Parameter(hidden = true) HttpServletRequest request);
}
