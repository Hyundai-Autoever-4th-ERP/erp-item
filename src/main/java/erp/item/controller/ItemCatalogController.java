package erp.item.controller;

import erp.item.controller.docs.ItemCatalogApi;
import erp.item.dto.request.CatalogRequests;
import erp.item.dto.response.ApiResult;
import erp.item.dto.response.CatalogData.CategoryNode;
import erp.item.dto.response.CatalogData.Conversion;
import erp.item.dto.response.CatalogData.Detail;
import erp.item.dto.response.CatalogData.NamedEntry;
import erp.item.dto.response.CatalogData.PriceChange;
import erp.item.dto.response.CatalogData.UnitFactor;
import erp.item.service.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.web.bind.annotation.RestController;

@RestController
class ItemCatalogController implements ItemCatalogApi {
    private final CatalogService catalogService;

    ItemCatalogController(CatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @Override
    public ApiResult<List<CategoryNode>> categories() {
        return ApiResult.success(catalogService.categories());
    }

    @Override
    public ApiResult<CategoryNode> saveCategory(CatalogRequests.Category input) {
        return ApiResult.success(catalogService.saveCategory(input.path()));
    }

    @Override
    public ApiResult<List<NamedEntry>> manufacturers() {
        return ApiResult.success(catalogService.manufacturers());
    }

    @Override
    public ApiResult<NamedEntry> createManufacturer(CatalogRequests.Name input) {
        return ApiResult.success(catalogService.createManufacturer(input.name()));
    }

    @Override
    public ApiResult<List<NamedEntry>> vehicleModels() {
        return ApiResult.success(catalogService.vehicleModels());
    }

    @Override
    public ApiResult<NamedEntry> createVehicleModel(CatalogRequests.Name input) {
        return ApiResult.success(catalogService.createVehicleModel(input.name()));
    }

    @Override
    public ApiResult<Detail> detail(String sku) {
        return ApiResult.success(catalogService.detail(sku));
    }

    @Override
    public ApiResult<Detail> replaceAssociations(String sku, CatalogRequests.Associations input) {
        return ApiResult.success(catalogService.replaceAssociations(sku, input));
    }

    @Override
    public ApiResult<UnitFactor> saveFactor(String sku, CatalogRequests.UnitFactor input) {
        return ApiResult.success(catalogService.saveFactor(sku, input));
    }

    @Override
    public ApiResult<Conversion> convert(String sku, String from, String to, BigDecimal quantity) {
        return ApiResult.success(catalogService.convert(sku, from, to, quantity));
    }

    @Override
    public ApiResult<List<PriceChange>> priceHistory(String sku, int page, int size, HttpServletRequest request) {
        boolean includeAudit = request.isUserInRole("ADMIN") || request.isUserInRole("HQ_MANAGER")
                || request.isUserInRole("HQ_STAFF");
        return ApiResult.success(catalogService.priceHistory(sku, page, size, includeAudit));
    }
}
