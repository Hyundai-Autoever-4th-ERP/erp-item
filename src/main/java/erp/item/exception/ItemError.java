package erp.item.exception;

import org.springframework.http.HttpStatus;

public class ItemError extends RuntimeException {
    final HttpStatus status;
    final String code;

    private ItemError(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static ItemError invalid() {
        return new ItemError(HttpStatus.BAD_REQUEST, "INVALID_REQUEST", "요청값을 확인해 주세요.");
    }

    public static ItemError missing() {
        return new ItemError(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", "해당 SKU의 부품이 없습니다.");
    }

    public static ItemError unknownReference() {
        return new ItemError(HttpStatus.NOT_FOUND, "CATALOG_ENTRY_NOT_FOUND", "등록된 제조사 또는 차종을 확인해 주세요.");
    }

    public static ItemError duplicateName() {
        return new ItemError(HttpStatus.CONFLICT, "DUPLICATE_CATALOG_NAME", "이미 등록된 이름입니다.");
    }

    public static ItemError unknownUnit() {
        return new ItemError(HttpStatus.BAD_REQUEST, "UNKNOWN_UNIT", "이 부품에 등록되지 않은 단위입니다.");
    }

    public static ItemError duplicate() {
        return new ItemError(HttpStatus.CONFLICT, "DUPLICATE_SKU", "이미 등록된 SKU입니다.");
    }
}
