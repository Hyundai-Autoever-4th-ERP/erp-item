package erp.item.integration;

import erp.item.config.TestAccessTokens;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

class ItemAccessTest extends ItemIntegrationSupport {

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
}
