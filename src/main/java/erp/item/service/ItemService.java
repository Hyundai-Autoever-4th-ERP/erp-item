package erp.item.service;

import erp.item.config.ItemListTiming;
import erp.item.domain.Item;
import erp.item.dto.request.CreateItemRequest;
import erp.item.dto.request.UpdateItemRequest;
import erp.item.dto.response.ItemPage;
import erp.item.exception.ItemError;
import erp.item.repository.ItemRepository;
import java.util.LinkedHashSet;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ItemService {
    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;
    private static final int MAX_SKUS = 100;

    private final ItemRepository itemRepository;

    public ItemService(ItemRepository itemRepository) {
        this.itemRepository = itemRepository;
    }

    public ItemPage list(String q, String category, boolean includeDescendants, String active,
            int page, Integer requestedSize, String skus) {
        int defaultSize = skus == null ? DEFAULT_PAGE_SIZE : MAX_PAGE_SIZE;
        int size = requestedSize == null ? defaultSize : requestedSize;
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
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
        // 중복을 제거하기 전 개수를 제한하고, 마지막 쉼표 뒤의 빈 품번도 검사한다.
        String[] codes = skus.split(",", MAX_SKUS + 1);
        if (codes.length > MAX_SKUS) {
            throw ItemError.invalid();
        }
        var unique = new LinkedHashSet<String>();
        for (String code : codes) {
            String sku = code.strip();
            if (sku.isEmpty()) {
                throw ItemError.invalid();
            }
            unique.add(sku);
        }
        return List.copyOf(unique);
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
