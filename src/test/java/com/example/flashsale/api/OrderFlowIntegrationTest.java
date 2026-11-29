package com.example.flashsale.api;

import com.example.flashsale.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Order flow over real HTTP against Redis, Kafka and Postgres in containers. */
class OrderFlowIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort
    int port;

    @Autowired
    StringRedisTemplate redis;

    @Autowired
    JsonMapper json;

    final HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    final String productId = "p-" + UUID.randomUUID();

    @AfterEach
    void closeClient() {
        http.close();
    }

    @Test
    void concurrentBuyersNeverOversell() throws Exception {
        int stock = 50;
        int buyers = 200;
        createSale(stock);

        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(buyers)) {
            for (int i = 0; i < buyers; i++) {
                String userId = "u-" + i + "-" + UUID.randomUUID();
                futures.add(pool.submit(() -> {
                    start.await();
                    return placeOrder(userId);
                }));
            }
            start.countDown(); // release all threads at once
        }

        List<HttpResponse<String>> responses = new ArrayList<>();
        for (Future<HttpResponse<String>> f : futures) {
            responses.add(f.get());
        }
        Map<Integer, Long> byStatus = responses.stream()
                .collect(Collectors.groupingBy(HttpResponse::statusCode, Collectors.counting()));

        assertThat(byStatus).containsOnlyKeys(202, 409);
        assertThat(byStatus.get(202)).isEqualTo(stock);
        assertThat(byStatus.get(409)).isEqualTo(buyers - stock);
        assertThat(responses).filteredOn(r -> r.statusCode() == 409)
                .extracting(r -> body(r).get("code").asString())
                .containsOnly("SOLD_OUT");

        Set<String> orderIds = new HashSet<>();
        responses.stream().filter(r -> r.statusCode() == 202)
                .forEach(r -> orderIds.add(body(r).get("orderId").asString()));
        assertThat(orderIds).hasSize(stock);

        assertThat(remaining()).isZero();
        assertThat(redis.opsForSet().size("sale:" + productId + ":buyers")).isEqualTo(stock);

        // Every accepted order reaches Postgres through Kafka, exactly once.
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            JsonNode stats = body(get("/admin/stats/" + productId));
            assertThat(stats.get("remaining").asLong()).isZero();
            assertThat(stats.get("buyers").asLong()).isEqualTo(stock);
            assertThat(stats.get("ordersInDb").asLong()).isEqualTo(stock);
        });
    }

    @Test
    void sameUserCannotBuyTwice() throws Exception {
        createSale(10);
        String userId = "u-" + UUID.randomUUID();

        HttpResponse<String> first = placeOrder(userId);
        HttpResponse<String> second = placeOrder(userId);

        assertThat(first.statusCode()).isEqualTo(202);
        assertThat(body(first).get("orderId").asString()).isNotBlank();
        assertThat(second.statusCode()).isEqualTo(409);
        assertThat(body(second).get("code").asString()).isEqualTo("ALREADY_PURCHASED");
        assertThat(second.headers().firstValue("Content-Type")).hasValueSatisfying(
                ct -> assertThat(ct).startsWith("application/problem+json"));
        assertThat(remaining()).isEqualTo(9);
    }

    @Test
    void unknownSaleIsNotFound() throws Exception {
        HttpResponse<String> order = placeOrder("u-" + UUID.randomUUID());
        assertThat(order.statusCode()).isEqualTo(404);
        assertThat(body(order).get("code").asString()).isEqualTo("SALE_NOT_FOUND");

        HttpResponse<String> stock = get("/products/" + productId + "/stock");
        assertThat(stock.statusCode()).isEqualTo(404);
    }

    @Test
    void stockEndpointReadsRedis() throws Exception {
        createSale(3);
        placeOrder("u-" + UUID.randomUUID());

        HttpResponse<String> stock = get("/products/" + productId + "/stock");
        assertThat(stock.statusCode()).isEqualTo(200);
        assertThat(body(stock).get("productId").asString()).isEqualTo(productId);
        assertThat(body(stock).get("remaining").asLong()).isEqualTo(2);
    }

    @Test
    void resetClearsBuyers() throws Exception {
        createSale(1);
        String userId = "u-" + UUID.randomUUID();
        assertThat(placeOrder(userId).statusCode()).isEqualTo(202);

        createSale(1);
        // Same user may buy again after the admin reset (still within the rate limit).
        assertThat(placeOrder(userId).statusCode()).isEqualTo(202);
    }

    @Test
    void invalidRequestsAreRejected() throws Exception {
        HttpResponse<String> blankUser = post("/orders", Map.of("userId", "", "productId", productId));
        assertThat(blankUser.statusCode()).isEqualTo(400);

        HttpResponse<String> negativeStock = post("/admin/sales", Map.of("productId", productId, "stock", -1));
        assertThat(negativeStock.statusCode()).isEqualTo(400);
    }

    // --- helpers -------------------------------------------------------------------------------

    private void createSale(int stock) throws Exception {
        HttpResponse<String> response = post("/admin/sales", Map.of("productId", productId, "stock", stock));
        assertThat(response.statusCode()).isEqualTo(201);
    }

    private HttpResponse<String> placeOrder(String userId) throws Exception {
        return post("/orders", Map.of("userId", userId, "productId", productId));
    }

    private long remaining() throws Exception {
        return body(get("/products/" + productId + "/stock")).get("remaining").asLong();
    }

    private HttpResponse<String> post(String path, Object payload) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private JsonNode body(HttpResponse<String> response) {
        return json.readTree(response.body());
    }
}
