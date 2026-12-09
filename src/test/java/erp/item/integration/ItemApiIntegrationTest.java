package erp.item.integration;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import erp.item.repository.ItemRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.Executors;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@TestPropertySource("classpath:test-auth.properties")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ItemApiIntegrationTest {
    private static final String ITEMS = "/api/v1/items";
    @Value("${JWT_SECRET}")
    private String secret;
    private final HttpClient client = HttpClient.newHttpClient();
    private final String sku = "TEST-" + UUID.randomUUID();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper mapper;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoSpyBean
    private ItemRepository repository;

    @AfterEach
    void removeFixture() {
        jdbc.update("DELETE FROM items WHERE sku = ?", sku);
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
            for (var response : java.util.List.of(first.get(), second.get())) {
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
    void cachesSuccessfulDetailsUntilTheItemChanges() throws Exception {
        String writer = token("HQ_STAFF", 300);
        String detail = ITEMS + "/" + sku;
        assertError("GET", detail, writer, null, 404, "ITEM_NOT_FOUND");
        json("POST", ITEMS, writer, createBody(), 201);
        JsonNode first = json("GET", detail, writer, null, 200);
        assertThat(json("GET", detail, writer, null, 200)).isEqualTo(first);
        verify(repository, times(2)).get(sku); // 미등록 조회 1회 + 등록 후 최초 조회 1회

        JsonNode updated = json("PATCH", detail, writer, "{\"unitPrice\":23,\"active\":false}", 200);
        assertThat(json("GET", detail, writer, null, 200)).isEqualTo(updated);
        assertThat(json("GET", detail, writer, null, 200)).isEqualTo(updated);
        verify(repository, times(3)).get(sku);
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

    private String createBody() {
        return createBody("검증 부품");
    }

    private String createBody(String name) {
        return """
                {"sku":"%s","name":"%s","category":"QA","unit":"EA","safetyStock":2,"unitPrice":10}
                """.formatted(sku, name);
    }

    private String token(String role, int seconds) throws Exception {
        Instant now = Instant.now();
        var claims = new JWTClaimsSet.Builder().subject("test-user").claim("role", role).claim("tokenType", "ACCESS")
                .expirationTime(Date.from(now.plusSeconds(seconds))).build();
        var signed = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.HS512).build(), claims);
        signed.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return signed.serialize();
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
