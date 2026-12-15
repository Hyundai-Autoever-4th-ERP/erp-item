package erp.item.controller.docs;

import erp.item.domain.Item;
import erp.item.dto.request.CreateItemRequest;
import erp.item.dto.request.UpdateItemRequest;
import erp.item.dto.response.ApiResult;
import erp.item.dto.response.ItemPage;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

@RequestMapping(value = "/api/v1/items", produces = "application/json")
@Tag(name = "부품")
@SecurityRequirement(name = "bearerAuth")
@ApiResponse(responseCode = "401", description = "UNAUTHORIZED · 토큰 없음 또는 만료",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
public interface ItemApi {
    @GetMapping
    @Operation(summary = "검색·필터 목록", description = "인증된 모든 역할. SKU 오름차순으로 조회합니다.")
    @ApiResponse(responseCode = "200", description = "부품 목록", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    ApiResult<ItemPage> list(
            @Parameter(description = "SKU·이름 부분 검색") @RequestParam(defaultValue = "") String q,
            @Parameter(description = "분류 경로") @RequestParam(required = false) String category,
            @Parameter(description = "true이면 선택한 분류의 하위 부품도 포함")
            @RequestParam(defaultValue = "false") boolean includeDescendants,
            @Parameter(description = "활성 여부. 생략 시 전체", schema = @Schema(type = "boolean"))
            @RequestParam(required = false) String active,
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "페이지 크기(1~100). 기본 20, skus 지정 시 기본 100")
            @RequestParam(required = false) Integer size,
            @Parameter(description = "쉼표로 구분한 SKU 최대 100개. 대소문자까지 일치하는 부품만 반환하며 중복·미등록 코드는 생략합니다.")
            @RequestParam(required = false) String skus
    );

    @GetMapping("/{sku}")
    @Operation(summary = "부품 상세·현재 단가", description = "비활성 SKU도 조회할 수 있습니다.")
    @ApiResponse(responseCode = "200", description = "부품 상세", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "404", description = "ITEM_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    ApiResult<Item> detail(@PathVariable String sku);

    @PostMapping
    @Operation(summary = "부품 등록", description = "ADMIN, HQ_MANAGER, HQ_STAFF. active 생략 시 true.")
    @ApiResponse(responseCode = "201", description = "신규 부품. Location 헤더에 상세 경로 반환", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "409", description = "DUPLICATE_SKU",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    ResponseEntity<ApiResult<Item>> create(@Valid @RequestBody CreateItemRequest input);

    @PatchMapping("/{sku}")
    @Operation(summary = "부품 정보 수정·비활성화",
            description = "ADMIN, HQ_MANAGER, HQ_STAFF. 단가가 바뀌면 로그인한 사번과 선택 입력한 사유를 기록합니다. active=false로 거래 이력을 보존합니다.")
    @ApiResponse(responseCode = "200", description = "수정된 부품", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "400", description = "INVALID_REQUEST",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "403", description = "FORBIDDEN",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    @ApiResponse(responseCode = "404", description = "ITEM_NOT_FOUND",
            content = @Content(schema = @Schema(implementation = ApiResult.class)))
    ApiResult<Item> update(@PathVariable String sku, @Valid @RequestBody UpdateItemRequest input,
                           @Parameter(hidden = true) Principal actor);
}
