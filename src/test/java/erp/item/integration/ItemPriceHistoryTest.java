package erp.item.integration;

import erp.item.config.TestAccessTokens;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class ItemPriceHistoryTest extends ItemIntegrationSupport {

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
}
