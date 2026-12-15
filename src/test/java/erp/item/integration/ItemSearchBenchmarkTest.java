package erp.item.integration;

import erp.item.config.TestAccessTokens;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "ITEM_SEARCH_BENCHMARK", matches = "true")
@SpringBootTest(properties = "GATEWAY_PEER=127.0.0.1", webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ItemSearchBenchmarkTest {
    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper mapper;

    @Test
    void compareSearches(@Autowired JdbcTemplate jdbc) throws Exception {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("item_benchmark");
        String token = TestAccessTokens.issue("benchmark", "HQ_STAFF", 600);
        try (HttpClient client = HttpClient.newHttpClient()) {
            String skus = IntStream.rangeClosed(1, 100).mapToObj(i -> "BENCH-%06d".formatted(i))
                    .collect(Collectors.joining(","));
            measure(client, token, "list", "size=20", 100042);
            measure(client, token, "sku", "q=bench-07777", 10);
            measure(client, token, "name", "q=" + URLEncoder.encode("브레이크", StandardCharsets.UTF_8), 106);
            measure(client, token, "batch", "skus=" + skus, 100);
        }
    }

    private void measure(HttpClient client, String token, String label, String query, int expected) throws Exception {
        URI uri = URI.create("http://127.0.0.1:" + port + "/api/v1/items?" + query);
        HttpRequest request = HttpRequest.newBuilder(uri).header("Authorization", "Bearer " + token).build();
        long[] samples = new long[40];
        for (int i = -10; i < samples.length; i++) {
            long start = System.nanoTime();
            var result = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (i >= 0) {
                samples[i] = System.nanoTime() - start;
            }
            assertThat(result.statusCode()).isEqualTo(200);
            assertThat(mapper.readTree(result.body()).at("/data/totalElements").asInt()).isEqualTo(expected);
        }
        Arrays.sort(samples);
        System.out.printf("ITEM_SEARCH %s p50=%.2f ms p95=%.2f ms%n",
                label, samples[19] / 1e6, samples[37] / 1e6);
    }
}
