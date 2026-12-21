package erp.item.integration;

import erp.item.config.TestAccessTokens;
import erp.item.repository.ItemRepository;
import erp.item.service.ItemService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(properties = "GATEWAY_PEER=127.0.0.1", webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ItemApiIntegrationTest {
    private static final String ITEMS = "/api/v1/items";
    private final HttpClient client = HttpClient.newHttpClient();
    private final String sku = "TEST-" + UUID.randomUUID();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ItemRepository repository;

    @AfterEach
    void removeFixture() {
        jdbc.update("DELETE FROM items WHERE sku IN (?, ?)", sku, sku + "-2");
        jdbc.update("DELETE FROM item_categories WHERE path = ?", sku + "/오일/합성유");
        jdbc.update("DELETE FROM item_manufacturers WHERE name = ?", sku);
        jdbc.update("DELETE FROM item_vehicle_models WHERE name IN (?, ?)", sku, sku + "-2");
    }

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

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void tracesMappedRequestsAndAuthFailuresWithoutPersonalData(CapturedOutput output) throws Exception {
        String id = "1234567890abcdef1234567890abcdef";
        String bearer = TestAccessTokens.issue("HQ-SENSITIVE", "HQ_STAFF", 300);
        URI endpoint = URI.create("http://127.0.0.1:" + port + ITEMS + "/" + sku + "?q=private-search");
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .header("X-Request-Id", id).header("Authorization", "Bearer " + bearer).build();
        var result = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(result.statusCode()).isEqualTo(404);
        assertThat(result.headers().firstValue("X-Request-Id")).contains(id);
        awaitTrace(output, "requestId=" + id + " method=GET route=/api/v1/items/{sku} status=404 durationMs=");
        for (String header : List.of("", "private-search", id.toUpperCase(), id + "a", id + "," + id)) {
            var invalid = HttpRequest.newBuilder(endpoint).header("Authorization", "Bearer malformed");
            if (!header.isEmpty()) {
                invalid.header("X-Request-Id", header);
            }
            var failure = client.send(invalid.build(), HttpResponse.BodyHandlers.ofString());
            assertThat(failure.statusCode()).isEqualTo(401);
            String generated = failure.headers().firstValue("X-Request-Id").orElseThrow();
            assertThat(generated).matches("[0-9a-f]{32}").isNotEqualTo(id);
            awaitTrace(output, "reason=claim_parse requestId=" + generated,
                    "requestId=" + generated + " method=GET route=- status=401");
        }
        String logs = output.getAll();
        for (String value : List.of("HQ-SENSITIVE", "private-search", sku, bearer, "Bearer malformed")) {
            assertThat(logs.contains(value)).as("요청 로그에 민감한 값이 포함됨").isFalse();
        }
    }

    private void awaitTrace(CapturedOutput output, String... expected) {
        // 클라이언트가 응답을 받은 뒤에 필터의 finally 로그가 기록될 수 있다.
        await().pollDelay(Duration.ZERO).pollInterval(Duration.ofMillis(20)).atMost(Duration.ofSeconds(3))
                .untilAsserted(() -> {
                    String logs = output.getAll();
                    for (String entry : expected) {
                        assertThat(logs.contains(entry)).as("요청 로그 누락 %s", entry).isTrue();
                    }
                });
    }

    @Test
    void enforcesBearerTokenAndWriteRole() throws Exception {
        for (String bearer : new String[]{null, "invalid", token("ADMIN", -300)}) {
            assertError("GET", ITEMS, bearer, null, 401, "UNAUTHORIZED");
        }
        String reader = token("BRANCH_STAFF", 300);
        assertError("POST", ITEMS, reader, createBody(), 403, "FORBIDDEN");
        assertError("PATCH", ITEMS + "/" + sku, reader, "{\"active\":false}", 403, "FORBIDDEN");
    }

    @Test
    void publishesSwaggerUiAndAllFourOperations() throws Exception {
        assertThat(call("GET", "/swagger-ui/index.html", null, null).statusCode()).isEqualTo(200);
        JsonNode spec = mapper.readTree(call("GET", "/v3/api-docs", null, null).body());
        JsonNode paths = spec.get("paths");
        JsonNode responses = paths.get(ITEMS).get("get").get("responses");
        assertResponseSchema(spec, responses.get("200"));
        assertResponseSchema(spec, responses.get("400"));
        assertThat(paths.get(ITEMS).get("post").get("responses").has("409")).isTrue();
        assertThat(paths.get(ITEMS + "/{sku}").get("get").get("responses").has("404")).isTrue();
        assertThat(paths.get(ITEMS + "/{sku}").get("patch").get("responses").has("403")).isTrue();
        assertThat(spec.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
    }

    @Test
    void buildsCategoryTreeFromRegisteredPathsAndExistingItems() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String path = ITEMS + "/catalog/categories";
        String leaf = sku + "/오일/합성유";
        var body = mapper.writeValueAsString(Map.of("path", leaf));
        json("PUT", path, writer, body, 200);
        json("PUT", path, writer, body, 200);
        json("POST", ITEMS, writer, createBody().replace("\"QA\"", "\"" + sku + "/필터\""), 201);
        var parentFilter = ITEMS + "?category=" + sku;
        assertThat(json("GET", parentFilter, writer, null, 200).get("totalElements").asInt()).isZero();
        assertThat(json("GET", parentFilter + "&includeDescendants=true", writer, null, 200)
                .get("totalElements").asInt()).isOne();
        var tree = json("GET", path, token("BRANCH_STAFF", 300), null, 200);
        var parents = new HashMap<String, String>();
        for (JsonNode node : tree) {
            String parent = node.get("parentPath").isNull() ? null : node.get("parentPath").asString();
            String key = node.get("path").asString();
            assertThat(parents).doesNotContainKey(key);
            parents.put(key, parent);
        }
        assertThat(parents).containsEntry(sku, null).containsEntry(sku + "/필터", sku)
                .containsEntry(sku + "/오일", sku).containsEntry(leaf, sku + "/오일");
        assertError("PUT", path, writer, "{\"path\":\"A//B\"}", 400, "INVALID_REQUEST");
    }

    @Test
    void validatesTheSameCategoryPathForCatalogAndItemWrites() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String detail = ITEMS + "/" + sku;
        List<String> invalid = List.of("Filter//oil", "Filter/", "/oil", "Filter/ /oil",
                "Filter/ oil", "Filter /oil", "Filter/oil ", "x".repeat(501));
        for (String path : invalid) {
            assertError("PUT", ITEMS + "/catalog/categories", writer, mapper.writeValueAsString(Map.of("path", path)),
                    400, "INVALID_REQUEST");
            assertError("POST", ITEMS, writer, createBody().replace("\"QA\"", mapper.writeValueAsString(path)),
                    400, "INVALID_REQUEST");
        }
        json("POST", ITEMS, writer, createBody(), 201);
        for (String path : invalid) {
            String body = mapper.writeValueAsString(Map.of("category", path, "unitPrice", 99));
            assertError("PATCH", detail, writer, body, 400, "INVALID_REQUEST");
        }
        JsonNode unchanged = json("GET", detail, writer, null, 200);
        assertThat(unchanged.get("category").asString()).isEqualTo("QA");
        assertThat(unchanged.get("unitPrice").asInt()).isEqualTo(10);
        String limit = "Filter/" + "x".repeat(493);
        String body = mapper.writeValueAsString(Map.of("category", limit));
        assertThat(json("PATCH", detail, writer, body, 200).get("category").asString()).isEqualTo(limit);
    }

    @Test
    void keepsLegacyCategoriesReadableAndAllowsOtherFieldsToChange() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String detail = ITEMS + "/" + sku;
        String legacy = sku + "//oil";
        json("POST", ITEMS, writer, createBody(), 201);
        jdbc.update("UPDATE items SET category = ? WHERE sku = ?", legacy, sku);
        JsonNode tree = json("GET", ITEMS + "/catalog/categories", writer, null, 200);
        var parents = new HashMap<String, JsonNode>();
        for (JsonNode node : tree) {
            parents.put(node.get("path").asString(), node.get("parentPath"));
        }
        assertThat(parents.get(legacy).isNull()).isTrue();
        JsonNode updated = json("PATCH", detail, writer, "{\"unitPrice\":15}", 200);
        assertThat(updated.get("category").asString()).isEqualTo(legacy);
        assertThat(updated.get("unitPrice").asInt()).isEqualTo(15);
        JsonNode corrected = json("PATCH", detail, writer, "{\"category\":\"Filter/oil\"}", 200);
        assertThat(corrected.get("category").asString()).isEqualTo("Filter/oil");
    }

    @Test
    void documentsPriceHistoryPagingAndResponses() throws Exception {
        JsonNode spec = mapper.readTree(call("GET", "/v3/api-docs", null, null).body());
        JsonNode operation = spec.get("paths").get(ITEMS + "/{sku}/price-history").get("get");
        var parameters = new HashMap<String, JsonNode>();
        for (JsonNode parameter : operation.required("parameters")) {
            parameters.put(parameter.required("name").asString(), parameter.required("schema"));
        }
        assertThat(parameters).containsOnlyKeys("sku", "page", "size");
        assertThat(parameters.get("page").required("type").asString()).isEqualTo("integer");
        assertThat(parameters.get("page").required("minimum").asInt()).isZero();
        assertThat(parameters.get("page").required("default").asInt()).isZero();
        assertThat(parameters.get("size").required("type").asString()).isEqualTo("integer");
        assertThat(parameters.get("size").required("minimum").asInt()).isOne();
        assertThat(parameters.get("size").required("maximum").asInt()).isEqualTo(100);
        assertThat(parameters.get("size").required("default").asInt()).isEqualTo(20);
        JsonNode responses = operation.required("responses");
        for (String status : List.of("200", "400", "401", "404")) {
            assertResponseSchema(spec, responses.required(status));
        }
        assertThat(responses.at("/200/description").asString()).contains("빈 배열");
        assertThat(operation.required("description").asString())
                .contains("changedBy", "reason", "HQ_STAFF", "HQ_MANAGER", "ADMIN");
    }

    @Test
    void recordsPriceChangesFromThePrincipalAndOnlyShowsAuditFieldsToEditors() throws Exception {
        String writer = TestAccessTokens.issue("HQ017", "HQ_STAFF", 300);
        String item = ITEMS + "/" + sku;
        String history = item + "/price-history";
        assertError("GET", history, writer, null, 404, "ITEM_NOT_FOUND");
        long id = json("POST", ITEMS, writer, createBody(), 201).get("id").asLong();
        for (String query : List.of("page=-1", "size=0", "size=101", "page=abc")) {
            assertError("GET", history + "?" + query, writer, null, 400, "INVALID_REQUEST");
        }
        assertThat(json("GET", history + "?page=0&size=100", writer, null, 200)).isEqualTo(mapper.createArrayNode());
        jdbc.update("INSERT INTO item_price_history (item_id, old_price, new_price) VALUES (?, 5, 10)", id);
        for (String body : List.of(
                "{\"unitPrice\":14,\"changedBy\":\"OTHER\"}",
                "{\"unitPrice\":14,\"priceChangeReason\":\"  \"}",
                "{\"unitPrice\":14,\"priceChangeReason\":null}",
                "{\"unitPrice\":14,\"priceChangeReason\":\"" + "가".repeat(201) + "\"}",
                "{\"active\":false,\"priceChangeReason\":\"단가 누락\"}")) {
            assertError("PATCH", item, writer, body, 400, "INVALID_REQUEST");
        }
        json("PATCH", item, writer, "{\"unitPrice\":14,\"priceChangeReason\":\"매입가 인상\"}", 200);
        json("PATCH", item, writer, "{\"unitPrice\":14.00,\"priceChangeReason\":\"같은 금액\"}", 200);
        for (String role : List.of("ADMIN", "HQ_MANAGER", "HQ_STAFF")) {
            JsonNode rows = json("GET", history, token(role, 300), null, 200);
            assertThat(rows.size()).isEqualTo(2);
            assertThat(rows.at("/0/changedBy").asString()).isEqualTo("HQ017");
            assertThat(rows.at("/0/reason").asString()).isEqualTo("매입가 인상");
            assertThat(rows.get(1).has("changedBy")).isFalse();
            assertThat(rows.get(1).has("reason")).isFalse();
        }
        for (String role : List.of("BRANCH_MANAGER", "BRANCH_STAFF")) {
            JsonNode rows = json("GET", history, token(role, 300), null, 200);
            assertThat(rows.at("/0/newPrice").asInt()).isEqualTo(14);
            assertThat(rows.get(0).has("changedBy")).isFalse();
            assertThat(rows.get(0).has("reason")).isFalse();
        }
        assertError("GET", history, null, null, 401, "UNAUTHORIZED");
    }

    @Test
    void priceHistoryOrdersConcurrentChangesAndSkipsUnchangedPrices() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String item = ITEMS + "/" + sku;
        String history = item + "/price-history";
        json("POST", ITEMS, writer, createBody(), 201);
        json("PATCH", item, writer, "{\"unitPrice\":10.00}", 200);
        json("PATCH", item, writer, "{\"active\":false}", 200);
        assertThat(json("GET", history, writer, null, 200).size()).isZero();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> call("PATCH", item, writer, "{\"unitPrice\":25}"));
            String manager = TestAccessTokens.issue("HQ002", "HQ_MANAGER", 300);
            var second = pool.submit(() -> call("PATCH", item, manager,
                    "{\"unitPrice\":30,\"priceChangeReason\":\"재계약\"}"));
            assertThat(first.get().statusCode()).isEqualTo(200);
            assertThat(second.get().statusCode()).isEqualTo(200);
        }
        var rows = json("GET", history, writer, null, 200);
        assertThat(rows.size()).isEqualTo(2);
        assertThat(rows.get(1).get("oldPrice").asInt()).isEqualTo(10);
        assertThat(rows.get(1).get("newPrice")).isEqualTo(rows.get(0).get("oldPrice"));
        assertThat(rows.get(0).get("changedAt").asString()).isNotBlank();
        for (JsonNode row : rows) {
            if (row.get("newPrice").asInt() == 30) {
                assertThat(row.get("changedBy").asString()).isEqualTo("HQ002");
                assertThat(row.get("reason").asString()).isEqualTo("재계약");
            } else {
                assertThat(row.get("changedBy").asString()).isEqualTo("test-user");
                assertThat(row.has("reason")).isFalse();
            }
        }
        assertThat(json("GET", item, writer, null, 200).get("unitPrice")).isEqualTo(rows.get(0).get("newPrice"));
        assertThat(json("GET", history + "?page=1&size=1", writer, null, 200).get(0)).isEqualTo(rows.get(1));
        assertError("GET", history + "?size=0", writer, null, 400, "INVALID_REQUEST");
    }

    @Test
    void replacesManufacturerAndManyToManyModelsAtomically() throws Exception {
        String writer = token("ADMIN", 300);
        String reader = token("BRANCH_STAFF", 300);
        String details = ITEMS + "/" + sku + "/catalog-details";
        String other = sku + "-2";
        json("POST", ITEMS, writer, createBody(), 201);
        json("POST", ITEMS, writer, createBody().replace(sku, other), 201);
        long maker = registerEntry("manufacturers", sku, writer);
        long sedan = registerEntry("vehicle-models", sku, writer);
        long suv = registerEntry("vehicle-models", other, writer);
        assertError("POST", ITEMS + "/catalog/manufacturers", writer, mapper.writeValueAsString(Map.of("name", sku)),
                409, "DUPLICATE_CATALOG_NAME");
        var body = mapper.writeValueAsString(Map.of("manufacturerId", maker, "vehicleModelIds", List.of(sedan, suv)));
        JsonNode detail = json("PUT", details, writer, body, 200);
        assertThat(detail.get("manufacturer").get("id").asLong()).isEqualTo(maker);
        assertThat(detail.get("vehicleModels").size()).isEqualTo(2);
        var second = json("PUT", ITEMS + "/" + other + "/catalog-details", writer,
                "{\"vehicleModelIds\":[" + sedan + "]}", 200);
        assertThat(second.get("vehicleModels").get(0).get("id").asLong()).isEqualTo(sedan);
        assertError("PUT", details, writer, "{\"vehicleModelIds\":[9223372036854775807]}", 404, "CATALOG_ENTRY_NOT_FOUND");
        assertError("PUT", details, writer, "{\"manufacturerId\":9223372036854775807,\"vehicleModelIds\":[]}", 404, "CATALOG_ENTRY_NOT_FOUND");
        assertThat(json("GET", details, reader, null, 200)).isEqualTo(detail);
        assertThat(json("PUT", details, writer, body, 200)).isEqualTo(detail);
        var cleared = json("PUT", details, writer, "{\"manufacturerId\":null,\"vehicleModelIds\":[]}", 200);
        assertThat(cleared.get("vehicleModels").size()).isZero();
        assertThat(cleared.get("manufacturer").isNull()).isTrue();
    }

    private long registerEntry(String type, String name, String writer) throws Exception {
        var path = ITEMS + "/catalog/" + type;
        var entry = json("POST", path, writer, mapper.writeValueAsString(Map.of("name", name)), 201);
        assertThat(json("GET", path, writer, null, 200)).anyMatch(entry::equals);
        return entry.get("id").asLong();
    }

    @Test
    void convertsBetweenSkuSpecificUnitsWithOneRoundingStep() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String path = ITEMS + "/" + sku + "/unit-conversions";
        json("POST", ITEMS, writer, createBody(), 201);
        json("POST", ITEMS, writer, createBody().replace(sku, sku + "-2"), 201);
        json("PUT", path, writer, "{\"unit\":\"BOX\",\"baseQuantity\":20}", 200);
        json("PUT", path, writer, "{\"unit\":\"PACK\",\"baseQuantity\":3}", 200);
        assertThat(json("GET", path + "?from=BOX&to=EA&quantity=2", writer, null, 200)
                .get("convertedQuantity").asInt()).isEqualTo(40);
        assertThat(json("GET", path + "?from=EA&to=BOX&quantity=1", writer, null, 200)
                .get("convertedQuantity").asDouble()).isEqualTo(0.05);
        assertThat(json("GET", path + "?from=BOX&to=PACK&quantity=1", writer, null, 200)
                .get("convertedQuantity").asDouble()).isEqualTo(6.66666667);
        json("PUT", path, writer, "{\"unit\":\"BOX\",\"baseQuantity\":12}", 200);
        assertThat(json("GET", path + "?from=BOX&to=EA&quantity=2", writer, null, 200)
                .get("convertedQuantity").asInt()).isEqualTo(24);
        assertError("GET", path.replace(sku, sku + "-2") + "?from=BOX&to=EA&quantity=2", writer, null, 400, "UNKNOWN_UNIT");
        assertError("PUT", path, writer, "{\"unit\":\"EA\",\"baseQuantity\":2}", 400, "INVALID_REQUEST");
        assertError("PUT", path, writer, "{\"unit\":\"BOX\",\"baseQuantity\":0}", 400, "INVALID_REQUEST");
        assertError("GET", path + "?from=EA&to=EA&quantity=-1", writer, null, 400, "INVALID_REQUEST");
        assertError("GET", path + "?from=EA&to=EA", writer, null, 400, "INVALID_REQUEST");
    }

    @Test
    void stripsBothEndsOfUnitsBeforeSavingAndConverting() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String detail = ITEMS + "/" + sku;
        String path = detail + "/unit-conversions";
        String body = createBody().replace("\"EA\"", "\" EA \"");
        JsonNode item = json("POST", ITEMS, writer, body, 201);
        assertThat(item.get("unit").asString()).isEqualTo("EA");
        assertThat(json("GET", detail, writer, null, 200).get("unit").asString()).isEqualTo("EA");
        assertError("PUT", path, writer, "{\"unit\":\" EA \",\"baseQuantity\":20}", 400, "INVALID_REQUEST");
        JsonNode factor = json("PUT", path, writer, "{\"unit\":\" BOX \",\"baseQuantity\":10}", 200);
        assertThat(factor.get("unit").asString()).isEqualTo("BOX");
        JsonNode result = json("GET", path + "?from=%20BOX%20&to=%20EA%20&quantity=2", writer, null, 200);
        assertThat(result.get("fromUnit").asString()).isEqualTo("BOX");
        assertThat(result.get("toUnit").asString()).isEqualTo("EA");
        assertThat(result.get("convertedQuantity").asInt()).isEqualTo(20);
    }

    @Test
    void legacyPaddedBaseUnitCannotBecomeAnAdditionalUnit() throws Exception {
        String writer = token("HQ_MANAGER", 300);
        String path = ITEMS + "/" + sku + "/unit-conversions";
        json("POST", ITEMS, writer, createBody(), 201);
        jdbc.update("UPDATE items SET unit = ' EA ' WHERE sku = ?", sku);
        assertError("PUT", path, writer, "{\"unit\":\"EA\",\"baseQuantity\":20}", 400, "INVALID_REQUEST");
        JsonNode result = json("GET", path + "?from=EA&to=%20EA%20&quantity=1", writer, null, 200);
        assertThat(result.get("convertedQuantity").asInt()).isOne();
        assertThat(repository.get(sku).unit()).isEqualTo(" EA ");
    }

    @Test
    void enforcesCatalogWritePermissionsAndDocumentsEndpoints() throws Exception {
        String reader = token("BRANCH_MANAGER", 300);
        assertError("GET", ITEMS + "/catalog/categories", null, null, 401, "UNAUTHORIZED");
        assertError("POST", ITEMS + "/catalog/manufacturers", reader, "{}", 403, "FORBIDDEN");
        assertError("POST", ITEMS + "/catalog/vehicle-models", reader, "{}", 403, "FORBIDDEN");
        for (String suffix : new String[]{"/catalog/categories", "/" + sku + "/catalog-details", "/" + sku + "/unit-conversions"}) {
            assertError("PUT", ITEMS + suffix, reader, "{}", 403, "FORBIDDEN");
        }
        assertError("GET", ITEMS + "/" + sku + "/catalog-details", reader, null, 404, "ITEM_NOT_FOUND");
        var paths = mapper.readTree(call("GET", "/v3/api-docs", null, null).body()).get("paths");
        assertThat(paths.get(ITEMS + "/{sku}/unit-conversions").has("get")).isTrue();
        assertThat(paths.get(ITEMS + "/{sku}/unit-conversions").has("put")).isTrue();
        assertThat(paths.get(ITEMS + "/{sku}/price-history").has("get")).isTrue();
    }

    private String createBody() {
        return createBody("검증 부품");
    }

    private String createBody(String name) {
        return """
                {"sku":"%s","name":"%s","category":"QA","unit":"EA","safetyStock":2,"unitPrice":10}
                """.formatted(sku, name);
    }

    private String token(String role, int seconds) {
        return TestAccessTokens.issue("test-user", role, seconds);
    }

    private void assertError(String method, String path, String bearer, String body, int status, String code) throws Exception {
        JsonNode error = json(method, path, bearer, body, status);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
    }

    private JsonNode json(String method, String path, String bearer, String body, int status) throws Exception {
        var response = call(method, path, bearer, body);
        assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(status);
        return payload(response, status < 400);
    }

    private JsonNode payload(HttpResponse<String> response, boolean success) throws Exception {
        JsonNode result = mapper.readTree(response.body());
        assertThat(result.required("success").booleanValue()).isEqualTo(success);
        assertThat(result.required(success ? "error" : "data").isNull()).isTrue();
        return result.required(success ? "data" : "error");
    }

    private HttpResponse<String> call(String method, String path, String bearer, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertResponseSchema(JsonNode spec, JsonNode response) {
        JsonNode media = response.required("content").properties().iterator().next().getValue();
        String ref = media.required("schema").required("$ref").asString();
        JsonNode properties = spec.at(ref.substring(1)).required("properties");
        assertThat(properties.has("success") && properties.has("data") && properties.has("error")).isTrue();
    }
}
