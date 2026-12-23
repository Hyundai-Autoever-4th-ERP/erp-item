package erp.item.integration;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;

class ItemCatalogIntegrationTest extends ItemIntegrationSupport {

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
}
