package erp.item.dto.response;

import erp.item.domain.Item;
import java.util.List;

public record ItemPage(List<Item> content, int page, int size, long totalElements, long totalPages) {
    public static ItemPage of(List<Item> content, int page, int size, long totalElements) {
        return new ItemPage(content, page, size, totalElements, Math.ceilDiv(totalElements, size));
    }
}
