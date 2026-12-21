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
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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
    @Operation(summary = "분류 경로 등록",
            description = "엔진/오일/합성유처럼 입력하면 상위 분류도 표시됩니다. 빈 구간과 각 구간의 앞뒤 공백은 허용하지 않습니다.")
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
    @Operation(summary = "부품별 단위 등록·수정",
            description = "추가 단위 1에 해당하는 기준 단위 수량을 입력합니다. 앞뒤 공백을 제거한 단위가 기준 단위와 같으면 등록할 수 없습니다.")
    ApiResult<UnitFactor> saveFactor(@PathVariable String sku, @Valid @RequestBody CatalogRequests.UnitFactor input);

    @GetMapping("/{sku}/unit-conversions")
    @Operation(summary = "수량 단위 변환", description = "두 단위의 앞뒤 공백을 제거한 뒤 환산하며 소수점 8자리로 반올림합니다.")
    ApiResult<Conversion> convert(@PathVariable String sku, @NotBlank @RequestParam String from,
            @NotBlank @RequestParam String to, @PositiveOrZero @Digits(integer = 16, fraction = 8) @RequestParam BigDecimal quantity);

    @GetMapping("/{sku}/price-history")
    @Operation(summary = "단가 변경 이력 최신순 조회",
            description = "로그인한 모든 직원이 변경 전후 단가와 변경 시각을 조회할 수 있습니다. "
                    + "변경자 사번(changedBy)과 사유(reason)는 HQ_STAFF, HQ_MANAGER, ADMIN에게만 표시하며 기록이 없으면 생략합니다.")
    @ApiResponse(responseCode = "200", description = "단가 변경 이력. 해당 페이지에 이력이 없으면 data는 빈 배열입니다.",
            useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST · page 또는 size의 형식이나 범위가 잘못됨",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "401", description = "UNAUTHORIZED · 유효한 액세스 토큰 없음",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "404", description = "ITEM_NOT_FOUND · 등록되지 않은 품번",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    ApiResult<List<PriceChange>> priceHistory(
            @Parameter(description = "부품 품번") @PathVariable String sku,
            @Parameter(description = "페이지 번호(0부터 시작)",
                    schema = @Schema(type = "integer", format = "int32", minimum = "0", defaultValue = "0"))
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지당 이력 수(1~100)",
                    schema = @Schema(type = "integer", format = "int32", minimum = "1", maximum = "100", defaultValue = "20"))
            @RequestParam(defaultValue = "20") int size,
            @Parameter(hidden = true) HttpServletRequest request);
}
