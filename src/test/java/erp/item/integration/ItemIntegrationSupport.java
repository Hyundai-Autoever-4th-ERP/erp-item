package erp.item.integration;

import erp.item.config.TestAccessTokens;
import erp.item.repository.ItemRepository;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = "GATEWAY_PEER=127.0.0.1", webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class ItemIntegrationSupport {
    static final String ITEMS = "/api/v1/items";
    final HttpClient client = HttpClient.newHttpClient();
    final String sku = "TEST-" + UUID.randomUUID();

    @LocalServerPort
    int port;

    @Autowired
    ObjectMapper mapper;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ItemRepository repository;

    @AfterEach
    void removeFixture() {
        jdbc.update("DELETE FROM items WHERE sku IN (?, ?)", sku, sku + "-2");
        jdbc.update("DELETE FROM item_categories WHERE path = ?", sku + "/오일/합성유");
        jdbc.update("DELETE FROM item_manufacturers WHERE name = ?", sku);
        jdbc.update("DELETE FROM item_vehicle_models WHERE name IN (?, ?)", sku, sku + "-2");
    }

    String createBody() {
        return createBody("검증 부품");
    }

    String createBody(String name) {
        return """
                {"sku":"%s","name":"%s","category":"QA","unit":"EA","safetyStock":2,"unitPrice":10}
                """.formatted(sku, name);
    }

    String token(String role, int seconds) {
        return TestAccessTokens.issue("test-user", role, seconds);
    }

    void assertError(String method, String path, String bearer, String body, int status, String code) throws Exception {
        JsonNode error = json(method, path, bearer, body, status);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
    }

    JsonNode json(String method, String path, String bearer, String body, int status) throws Exception {
        var response = call(method, path, bearer, body);
        assertThat(response.statusCode()).as("%s %s: %s", method, path, response.body()).isEqualTo(status);
        return payload(response, status < 400);
    }

    JsonNode payload(HttpResponse<String> response, boolean success) throws Exception {
        JsonNode result = mapper.readTree(response.body());
        assertThat(result.required("success").booleanValue()).isEqualTo(success);
        assertThat(result.required(success ? "error" : "data").isNull()).isTrue();
        return result.required(success ? "data" : "error");
    }

    HttpResponse<String> call(String method, String path, String bearer, String body) throws Exception {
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

    void assertResponseSchema(JsonNode spec, JsonNode response) {
        JsonNode media = response.required("content").properties().iterator().next().getValue();
        String ref = media.required("schema").required("$ref").asString();
        JsonNode properties = spec.at(ref.substring(1)).required("properties");
        assertThat(properties.has("success") && properties.has("data") && properties.has("error")).isTrue();
    }
}
