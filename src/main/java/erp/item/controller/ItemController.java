package erp.item.controller;

import erp.item.controller.docs.ItemApi;
import erp.item.domain.Item;
import erp.item.dto.request.CreateItemRequest;
import erp.item.dto.request.UpdateItemRequest;
import erp.item.dto.response.ApiResult;
import erp.item.dto.response.ItemPage;
import erp.item.service.ItemService;
import java.net.URI;
import java.security.Principal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

@RestController
class ItemController implements ItemApi {
    private final ItemService itemService;

    ItemController(ItemService itemService) {
        this.itemService = itemService;
    }

    @Override
    public ApiResult<ItemPage> list(String q, String category, boolean includeDescendants, String active,
            int page, Integer size, String skus) {
        return ApiResult.success(itemService.list(q, category, includeDescendants, active, page, size, skus));
    }

    @Override
    public ApiResult<Item> detail(String sku) {
        return ApiResult.success(itemService.get(sku));
    }

    @Override
    public ResponseEntity<ApiResult<Item>> create(CreateItemRequest input) {
        Item item = itemService.create(input);
        URI location = UriComponentsBuilder.fromPath("/api/v1/items/{sku}")
                .encode()
                .buildAndExpand(item.sku())
                .toUri();
        return ResponseEntity.created(location).body(ApiResult.success(item));
    }

    @Override
    public ApiResult<Item> update(String sku, UpdateItemRequest input, Principal actor) {
        return ApiResult.success(itemService.update(sku, input, actor.getName()));
    }
}
