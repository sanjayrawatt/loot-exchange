package io.github.sanjayrawatt.checkout.order;

import io.github.sanjayrawatt.checkout.order.domain.OrderRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

@Import(TestcontainersConfiguration.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OrderApiIntegrationTest {

    private static final String BODY = """
            {"customerId":"c1","items":[{"productId":"p1","quantity":2,"unitPricePaise":250},
                                        {"productId":"p2","quantity":1,"unitPricePaise":100}]}
            """;

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private JsonMapper json;

    @Autowired
    private OrderRepository orders;

    @Autowired
    private JdbcTemplate jdbc;

    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void clean() {
        orders.deleteAll();
        jdbc.update("DELETE FROM outbox_messages");
    }

    private HttpResponse<String> post(String key, String body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/orders"))
                .header("Content-Type", "application/json")
                .header("Idempotency-Key", key)
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest req = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return http.send(req, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void placeThenFetchOrder() throws Exception {
        HttpResponse<String> created = post("key-1", BODY);
        assertThat(created.statusCode()).isEqualTo(201);
        JsonNode node = json.readTree(created.body());
        assertThat(node.get("status").asString()).isEqualTo("PENDING");
        assertThat(node.get("totalPaise").asLong()).isEqualTo(600);

        HttpResponse<String> fetched = get("/orders/" + node.get("id").asString());
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(json.readTree(fetched.body()).get("items")).hasSize(2);
    }

    @Test
    void retryWithSameKeyReturnsSameOrder() throws Exception {
        String first = json.readTree(post("key-2", BODY).body()).get("id").asString();

        HttpResponse<String> retry = post("key-2", BODY);

        assertThat(retry.statusCode()).isEqualTo(200);
        assertThat(retry.headers().firstValue("Idempotent-Replayed")).contains("true");
        assertThat(json.readTree(retry.body()).get("id").asString()).isEqualTo(first);
        assertThat(orders.count()).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIs422() throws Exception {
        post("key-3", BODY);

        HttpResponse<String> other = post("key-3", BODY.replace("\"quantity\":2", "\"quantity\":5"));

        assertThat(other.statusCode()).isEqualTo(422);
        assertThat(orders.count()).isEqualTo(1);
    }

    @Test
    void sameKeyFromDifferentCustomersCreatesTwoOrders() throws Exception {
        HttpResponse<String> a = post("shared-key", BODY);
        HttpResponse<String> b = post("shared-key", BODY.replace("\"c1\"", "\"c2\""));

        assertThat(a.statusCode()).isEqualTo(201);
        assertThat(b.statusCode()).isEqualTo(201);
        assertThat(orders.count()).isEqualTo(2);
    }

    @Test
    void fiftyConcurrentRetriesCreateExactlyOneOrder() throws Exception {
        int requests = 50;
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();

        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < requests; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return post("same-key", BODY);
                }));
            }
            gate.countDown();

            List<HttpResponse<String>> responses = new ArrayList<>();
            for (Future<HttpResponse<String>> f : futures) {
                responses.add(f.get());
            }

            Set<Integer> statuses = responses.stream().map(HttpResponse::statusCode).collect(Collectors.toSet());
            Set<String> ids = responses.stream()
                    .map(r -> json.readTree(r.body()).get("id").asString())
                    .collect(Collectors.toSet());

            assertThat(statuses).isSubsetOf(201, 200);
            assertThat(responses).filteredOn(r -> r.statusCode() == 201).hasSize(1);
            assertThat(ids).hasSize(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM order_items", Long.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_messages", Long.class)).isEqualTo(1);
    }
}
