package erp.item.service;

import erp.item.exception.ItemError;

final class CategoryPath {
    private CategoryPath() {}

    static void validate(String path) {
        for (String segment : path.split("/", -1)) {
            if (segment.isBlank() || !segment.equals(segment.strip())) {
                throw ItemError.invalid();
            }
        }
    }
}
