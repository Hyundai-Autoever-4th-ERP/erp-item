package erp.item.service;

import erp.item.config.ItemListTiming;
import erp.item.domain.Item;
import erp.item.dto.request.CreateItemRequest;
import erp.item.dto.request.UpdateItemRequest;
import erp.item.dto.response.ItemPage;
import erp.item.exception.ItemError;
import erp.item.repository.ItemRepository;
import java.util.Arrays;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ItemService {
    private final ItemRepository itemRepository;

    public ItemService(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    public ItemPage list(String q, String category, boolean includeDescendants, String active,
            int page, Integer requestedSize, String skus) {
        int defaultSize = skus == null ? 20 : 100;
        int size = requestedSize == null ? defaultSize : requestedSize;
        if (page < 0 || size < 1 || size > 100) {
            throw ItemError.invalid();
        }
        if (active != null && !active.equals("true") && !active.equals("false")) {
            throw ItemError.invalid();
        }
        Boolean activeFilter = active == null ? null : Boolean.valueOf(active);
        List<String> codes = parseSkus(skus);
        long start = System.nanoTime();
        try {
            return itemRepository.list(q, category, includeDescendants, activeFilter, page, size, codes);
        } finally {
            ItemListTiming.recordLookup(start);
        }
    }

    private List<String> parseSkus(String skus) {
        if (skus == null) {
            return List.of();
        }
        String[] codes = skus.split(",", -1);
        if (codes.length > 100 || Arrays.stream(codes).anyMatch(String::isBlank)) {
            throw ItemError.invalid();
        }
        return Arrays.stream(codes).map(String::strip).distinct().toList();
    }

    public Item get(String sku) {
        return itemRepository.get(sku);
    }

    public Item create(CreateItemRequest input) {
        if (input.sku() != null && !input.sku().equals(input.sku().strip())) {
            throw ItemError.invalid();
        }
        CategoryPath.validate(input.category());
        return itemRepository.create(input);
    }

    public Item update(String sku, UpdateItemRequest input, String employeeNumber) {
        if (input.empty()) {
            throw ItemError.invalid();
        }
        if (input.priceChangeReason != null && (input.unitPrice == null || input.priceChangeReason.isBlank())) {
            throw ItemError.invalid();
        }
        if (input.category != null) {
            CategoryPath.validate(input.category);
        }
        return itemRepository.update(sku, input, employeeNumber);
    }
}
