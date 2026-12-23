package erp.item.integration;

import erp.item.service.ItemService;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class ItemApiIntegrationTest extends ItemIntegrationSupport {

    @Test
    @org.springframework.transaction.annotation.Transactional(isolation = org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    void firstPageKeepsExactTotalsAndSkuOrder() {
        jdbc.execute("CREATE TEMP TABLE items (LIKE public.items INCLUDING ALL) ON COMMIT DROP");
        assertThat(repository.list("", null, false, null, 0, 1, java.util.List.of()).totalElements()).isZero();
        jdbc.execute("INSERT INTO items(sku,name,category,unit,safety_stock,unit_price,active) "
                + "VALUES ('B','B','QA','EA',0,1,true), ('A','A','QA','EA',0,1,false)");
        long total = jdbc.queryForObject("SELECT count(*) FROM items", Long.class);
        var first = repository.list("", null, false, null, 0, 1, java.util.List.of());
        assertThat(first.totalElements()).isEqualTo(total);
        assertThat(first.totalPages()).isEqualTo(total);
        assertThat(first.content().stream().map(item -> item.sku()).toList())
                .isEqualTo(jdbc.queryForList("SELECT sku FROM items ORDER BY sku LIMIT 1", String.class));
        var beyond = repository.list("", null, false, null, Math.toIntExact(total + 1), 1, java.util.List.of());
        assertThat(beyond.content()).isEmpty();
        assertThat(beyond.totalElements()).isEqualTo(total);
    }

    @Test
    void createSearchChangePriceAndDeactivate() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String reader = token("BRANCH_STAFF", 300);
        var created = call("POST", ITEMS, writer, createBody());
        assertThat(created.statusCode()).isEqualTo(201);
        String detail = created.headers().firstValue("Location").orElseThrow();
        assertThat(detail).isEqualTo(ITEMS + "/" + sku);
        JsonNode item = payload(created, true);
        assertThat(item.get("id").asLong()).isPositive();
        assertThat(item.get("active").asBoolean()).isTrue();
        assertThat(json("GET", detail, reader, null, 200)).isEqualTo(item);
        assertError("POST", ITEMS, writer, createBody(), 409, "DUPLICATE_SKU");

        JsonNode page = json("GET", ITEMS + "?q=" + sku.toLowerCase() + "&active=true&size=1&category=QA", reader, null, 200);
        assertThat(page.get("content").get(0)).isEqualTo(item);
        assertThat(page.get("totalElements").asInt()).isOne();
        assertThat(page.get("totalPages").asInt()).isOne();

        var changed = json("PATCH", detail, token("HQ_MANAGER", 300),
                "{\"active\":false,\"unitPrice\":12.75,\"safetyStock\":0}", 200);
        assertThat(changed.get("active").asBoolean()).isFalse();
        assertThat(changed.get("unitPrice").asDouble()).isEqualTo(12.75);
        assertThat(changed.get("name")).isEqualTo(item.get("name"));
        assertThat(json("GET", detail, reader, null, 200)).isEqualTo(changed);
        assertThat(json("GET", ITEMS + "?q=" + sku + "&active=true", reader, null, 200)
                .get("content").size()).isZero();
    }

    @Test
    void looksUpExactSkusWithExistingFiltersAndPaging() throws Exception {
        String reader = token("BRANCH_STAFF", 300);
        String first = "ENG-OIL-5W30-1L";
        String second = "ENG-OIL-5W30-4L";
        String query = ITEMS + "?skus=" + second + ",%20" + first + "," + second + ",ENG-OIL,missing";
        JsonNode result = json("GET", query, reader, null, 200);
        assertThat(result.get("totalElements").asInt()).isEqualTo(2);
        assertThat(result.at("/content/0/sku").asString()).isEqualTo(first);
        assertThat(result.at("/content/1/sku").asString()).isEqualTo(second);
        String parentCategory = "&category=" + java.net.URLEncoder.encode("엔진", java.nio.charset.StandardCharsets.UTF_8);
        assertThat(json("GET", query + parentCategory, reader, null, 200).get("totalElements").asInt()).isZero();
        JsonNode descendants = json("GET", query + parentCategory + "&includeDescendants=true&size=1",
                reader, null, 200);
        assertThat(descendants.get("totalElements").asInt()).isEqualTo(2);
        assertThat(descendants.get("totalPages").asInt()).isEqualTo(2);
        assertThat(descendants.at("/content/0/sku").asString()).isEqualTo(first);
        JsonNode next = json("GET", query + "&size=1&page=1&active=true&q=5W30", reader, null, 200);
        assertThat(next.get("totalPages").asInt()).isEqualTo(2);
        assertThat(next.at("/content/0/sku").asString()).isEqualTo(second);
        assertThat(json("GET", query + "&active=false", reader, null, 200).get("content").size()).isZero();
        assertThat(json("GET", ITEMS + "?skus=eng-oil-5w30-1l", reader, null, 200).get("content").size()).isZero();
        for (String invalid : new String[]{"", "a,,b", "a,", "%20", "a,".repeat(100) + "b"}) {
            assertError("GET", ITEMS + "?skus=" + invalid, reader, null, 400, "INVALID_REQUEST");
        }
    }

    @Test
    void searchesLiteralWildcardsAndKeepsTotalsBeyondTheLastPage() throws Exception {
        String writer = token("HQ_STAFF", 300);
        json("POST", ITEMS, writer, createBody("오일필터! 50%_A"), 201);
        json("POST", ITEMS, writer, createBody("오일필터! 5000BA").replace(sku, sku + "-2"), 201);
        String query = ITEMS + "?skus=" + sku + "," + sku + "-2";
        String search = java.net.URLEncoder.encode("오일필터! 50%_a", java.nio.charset.StandardCharsets.UTF_8);
        JsonNode result = json("GET", query + "&q=" + search, writer, null, 200);
        assertThat(result.get("totalElements").asInt()).isOne();
        assertThat(result.at("/content/0/sku").asString()).isEqualTo(sku);
        JsonNode empty = json("GET", query + "&page=2&size=1", writer, null, 200);
        assertThat(empty.get("content").size()).isZero();
        assertThat(empty.get("totalElements").asInt()).isEqualTo(2);
        assertThat(empty.get("totalPages").asInt()).isEqualTo(2);
    }

    @Test
    void returnsMoreThanTwentyRequestedSkusByDefault() throws Exception {
        String reader = token("HQ_STAFF", 300);
        var codes = jdbc.queryForList("SELECT sku FROM items ORDER BY sku LIMIT 21", String.class);
        assertThat(codes).hasSize(21);
        JsonNode page = json("GET", ITEMS + "?skus=" + String.join(",", codes), reader, null, 200);
        assertThat(page.get("content").size()).isEqualTo(21);
        assertThat(json("GET", ITEMS, reader, null, 200).get("size").asInt()).isEqualTo(20);
    }

    @Test
    void assignsDistinctSkusToConcurrentCreates() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String body = mapper.writeValueAsString(Map.of("name", sku, "category", "QA",
                "unit", "EA", "safetyStock", 0, "unitPrice", 10));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> call("POST", ITEMS, writer, body));
            var second = executor.submit(() -> call("POST", ITEMS, writer, body));
            var codes = new java.util.HashSet<String>();
            for (var response : List.of(first.get(), second.get())) {
                assertThat(response.statusCode()).isEqualTo(201);
                String code = payload(response, true).required("sku").asString();
                assertThat(codes.add(code)).isTrue();
                String location = response.headers().firstValue("Location").orElseThrow();
                assertThat(location).isEqualTo(ITEMS + "/" + code);
                assertThat(json("GET", location, writer, null, 200).required("name").asString()).isEqualTo(sku);
            }
            assertError("POST", ITEMS, writer, createBody().replace(sku, "  "), 400, "INVALID_REQUEST");
        } finally {
            jdbc.update("DELETE FROM items WHERE name = ?", sku);
        }
    }

    @Test
    void rejectsSkusThatCannotBeUsedInListOrDetailRequestsBeforeSaving() throws Exception {
        String writer = token("HQ_STAFF", 300);
        for (String invalid : List.of("", ".", "..", "FLT,001", "FLT/001", "FLT\\001", "FLT;001",
                "FLT%001", "FLT\n001", "FLT\t001", "FLT\0A")) {
            String body = mapper.writeValueAsString(Map.of("sku", invalid, "name", sku, "category", "QA",
                    "unit", "EA", "safetyStock", 0, "unitPrice", 10));
            assertError("POST", ITEMS, writer, body, 400, "INVALID_REQUEST");
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM items WHERE name = ?", Long.class, sku)).isZero();
    }

    @Test
    void readsAndUpdatesAnEncodedSkuThroughTheReturnedLocation() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String code = sku + "-오일 1.5+L_#3?";
        try {
            var created = call("POST", ITEMS, writer, createBody().replace(sku, code));
            assertThat(created.statusCode()).isEqualTo(201);
            String location = created.headers().firstValue("Location").orElseThrow();
            assertThat(json("GET", location, writer, null, 200).get("sku").asString()).isEqualTo(code);
            json("PATCH", location, writer, "{\"unitPrice\":20}", 200);
            assertThat(json("GET", location, writer, null, 200).get("unitPrice").asInt()).isEqualTo(20);
        } finally {
            jdbc.update("DELETE FROM items WHERE sku = ?", code);
        }
    }

    @Test
    void rejectsPaddedSkusAndLooksUpTheSameItemByItsExactCode() throws Exception {
        String writer = token("HQ_STAFF", 300);
        for (String padded : List.of(" " + sku, sku + " ", "\u2003" + sku, sku + "\t")) {
            String body = createBody().replace("\"" + sku + "\"", mapper.writeValueAsString(padded));
            assertError("POST", ITEMS, writer, body, 400, "INVALID_REQUEST");
        }
        JsonNode created = json("POST", ITEMS, writer, createBody(), 201);
        assertThat(json("GET", ITEMS + "/" + sku, writer, null, 200)).isEqualTo(created);
        JsonNode page = json("GET", ITEMS + "?skus=%20" + sku + "%20," + sku, writer, null, 200);
        assertThat(page.get("totalElements").asInt()).isOne();
        assertThat(page.at("/content/0")).isEqualTo(created);
    }

    @Test
    void limitsNameToHundredCharactersOnCreateAndUpdate() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String limit = "품".repeat(100);
        String overLimit = limit + "명";
        assertError("POST", ITEMS, writer, createBody(overLimit), 400, "INVALID_REQUEST");
        assertThat(json("POST", ITEMS, writer, createBody(limit), 201).get("name").asString()).isEqualTo(limit);
        String detail = ITEMS + "/" + sku;
        String updated = "명".repeat(100);
        json("PATCH", detail, writer, mapper.writeValueAsString(Map.of("name", updated)), 200);
        assertError("PATCH", detail, writer, mapper.writeValueAsString(Map.of("name", overLimit)),
                400, "INVALID_REQUEST");
        assertThat(json("GET", detail, writer, null, 200).get("name").asString()).isEqualTo(updated);
    }

    @Test
    void readsPriceAndStatusChangedByAnotherSlot() throws Exception {
        String writer = token("HQ_STAFF", 300);
        json("POST", ITEMS, writer, createBody(), 201);
        ItemService otherSlot = new ItemService(repository);
        assertThat(otherSlot.get(sku).active()).isTrue();
        json("PATCH", ITEMS + "/" + sku, writer, "{\"unitPrice\":23,\"active\":false}", 200);
        assertThat(otherSlot.get(sku).active()).isFalse();
        assertThat(otherSlot.get(sku).unitPrice()).isEqualByComparingTo("23");
    }

    @Test
    void readsAnItemCreatedAfterAnEarlierMiss() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String detail = ITEMS + "/" + sku;
        assertError("GET", detail, writer, null, 404, "ITEM_NOT_FOUND");
        json("POST", ITEMS, writer, createBody(), 201);
        assertThat(json("GET", detail, writer, null, 200).get("sku").asString()).isEqualTo(sku);
    }

    @Test
    void rejectsMalformedRequestsWithoutChangingTheItem() throws Exception {
        String admin = token("ADMIN", 300);
        JsonNode original = json("POST", ITEMS, admin, createBody(), 201);
        for (String body : new String[]{"{}", "{\"sku\":\"other\"}", "{\"unit\":\"SET\"}", "{\"name\":null}",
                "{\"category\":\"  \"}", "{\"safetyStock\":1.5}", "{\"unitPrice\":-1}"}) {
            assertError("PATCH", ITEMS + "/" + sku, admin, body, 400, "INVALID_REQUEST");
        }
        assertThat(json("GET", ITEMS + "/" + sku, admin, null, 200)).isEqualTo(original);
        assertError("POST", ITEMS, admin, "{}", 400, "INVALID_REQUEST");
        for (String filter : new String[]{"size=0", "size=101", "page=-1", "page=no", "active=yes"}) {
            assertError("GET", ITEMS + "?" + filter, admin, null, 400, "INVALID_REQUEST");
        }
        String missing = ITEMS + "/missing-" + sku;
        assertError("PATCH", missing, admin, "{\"active\":false}", 404, "ITEM_NOT_FOUND");
        assertError("GET", missing, admin, null, 404, "ITEM_NOT_FOUND");
    }
}
