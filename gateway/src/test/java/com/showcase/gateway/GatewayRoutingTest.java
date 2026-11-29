package com.showcase.gateway;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class GatewayRoutingTest {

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

    @BeforeEach
    void reset() {
        orderService.reset();
    }

    @Test
    void routesOrderApiToTheOrderServiceKeepingThePath() {
        client.post().uri("/api/orders/abc/confirm").exchange().expectStatus().isOk();

        assertThat(orderService.last().method()).isEqualTo("POST");
        assertThat(orderService.last().path()).isEqualTo("/api/orders/abc/confirm");
    }

    @Test
    void routesReadModelAndInventory() {
        client.get().uri("/api/order-views?customerId=c1").exchange().expectStatus().isOk();
        assertThat(orderService.last().path()).isEqualTo("/api/order-views");

        client.get().uri("/api/inventory/PROD-001").exchange().expectStatus().isOk();
        assertThat(orderService.last().path()).isEqualTo("/api/inventory/PROD-001");
    }

    @Test
    void unknownPathsAreNotRouted() {
        client.get().uri("/actuator/env").exchange().expectStatus().isNotFound();
        assertThat(orderService.last()).isNull();
    }

    @Test
    void generatesACorrelationIdAndSendsItBothWays() {
        String returned = client.get().uri("/api/orders").exchange()
                .expectStatus().isOk()
                .returnResult(String.class).getResponseHeaders().getFirst(CorrelationIdFilter.HEADER);

        assertThat(returned).isNotBlank();
        assertThat(orderService.last().correlationId()).isEqualTo(returned);
    }

    @Test
    void keepsAWellFormedIncomingCorrelationId() {
        client.get().uri("/api/orders").header(CorrelationIdFilter.HEADER, "abc-123").exchange()
                // exactly once, even though the downstream service echoes it too
                .expectHeader().valueEquals(CorrelationIdFilter.HEADER, "abc-123");

        assertThat(orderService.last().correlationId()).isEqualTo("abc-123");
    }

    @Test
    void replacesAMalformedIncomingCorrelationId() {
        String malicious = "x INFO fake log line";

        client.get().uri("/api/orders").header(CorrelationIdFilter.HEADER, malicious).exchange()
                .expectStatus().isOk();

        assertThat(orderService.last().correlationId()).isNotEqualTo(malicious).matches("[A-Za-z0-9-]{1,64}");
    }
}
