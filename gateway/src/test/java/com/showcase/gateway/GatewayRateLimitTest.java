package com.showcase.gateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        // 1 req/s sustained, burst of 3: a quick 6-request burst must hit the limit
        "gateway.rate-limit.replenish-rate=1",
        "gateway.rate-limit.burst-capacity=3"
})
@Testcontainers
class GatewayRateLimitTest {

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static final StubOrderService orderService = new StubOrderService();

    @DynamicPropertySource
    static void routeToStub(DynamicPropertyRegistry registry) {
        registry.add("ORDER_SERVICE_URL", orderService::url);
    }

    @Autowired
    WebTestClient client;

    @Test
    void burstOverTheLimitGets429WithCorrelationId() {
        List<HttpStatus> statuses = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            client.get().uri("/api/orders").exchange()
                    .expectHeader().exists(CorrelationIdFilter.HEADER)
                    .expectBody().consumeWith(result -> statuses.add(HttpStatus.valueOf(result.getStatus().value())));
        }

        assertThat(statuses.subList(0, 3)).containsOnly(HttpStatus.OK);
        assertThat(statuses).contains(HttpStatus.TOO_MANY_REQUESTS);
    }
}
