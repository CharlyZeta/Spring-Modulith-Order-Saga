package com.showcase.gateway;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.response-timeout=500ms",
        "resilience4j.circuitbreaker.instances.orderService.sliding-window-size=3",
        "resilience4j.circuitbreaker.instances.orderService.minimum-number-of-calls=3",
        "resilience4j.circuitbreaker.instances.orderService.wait-duration-in-open-state=1h"
})
@Testcontainers
class GatewayResilienceTest {

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

    static final StubOrderService orderService = new StubOrderService();

    @DynamicPropertySource
    static void routeToStub(DynamicPropertyRegistry registry) {
        registry.add("ORDER_SERVICE_URL", orderService::url);
    }

    @Autowired WebTestClient client;
    @Autowired CircuitBreakerRegistry circuitBreakers;

    @BeforeEach
    void reset() {
        orderService.reset();
        circuitBreakers.circuitBreaker("orderService").reset();
    }

    @Test
    void transientFailureOnGetIsRetried() {
        client.get().uri("/api/orders/flaky").exchange().expectStatus().isOk();

        assertThat(orderService.hits("/api/orders/flaky")).isEqualTo(2);
    }

    @Test
    void postIsNeverRetried() {
        client.post().uri("/api/orders/down").exchange().expectStatus().isEqualTo(503);

        assertThat(orderService.hits("/api/orders/down")).as("a retried POST could duplicate an order").isEqualTo(1);
    }

    @Test
    void applicationErrorsPassThroughUntouched() {
        client.get().uri("/api/orders/bug").exchange().expectStatus().isEqualTo(500);

        assertThat(orderService.hits("/api/orders/bug")).as("500 is not retried").isEqualTo(1);
        assertThat(circuitBreakers.circuitBreaker("orderService").getMetrics().getNumberOfFailedCalls()).isZero();
    }

    @Test
    void slowBackendTimesOutIntoAProblemDetailFallback() {
        long start = System.nanoTime();
        client.mutate().responseTimeout(Duration.ofSeconds(10)).build()
                .get().uri("/api/orders/slow").exchange()
                .expectStatus().isEqualTo(503)
                .expectHeader().valueEquals(HttpHeaders.RETRY_AFTER, FallbackController.RETRY_AFTER_SECONDS)
                .expectHeader().exists(CorrelationIdFilter.HEADER)
                .expectBody().jsonPath("$.title").isEqualTo("Service Unavailable");

        // 3 attempts x 500ms response timeout + backoff, far below the 3s the backend would take per call
        assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofMillis(2900));
    }

    @Test
    void repeatedFailuresOpenTheCircuitAndStopHittingTheService() {
        for (int i = 0; i < 3; i++) {
            client.get().uri("/api/orders/down").exchange().expectStatus().isEqualTo(503);
        }
        assertThat(circuitBreakers.circuitBreaker("orderService").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        int hitsWhenOpened = orderService.hits("/api/orders/down");

        client.get().uri("/api/orders/down").exchange().expectStatus().isEqualTo(503);
        client.get().uri("/api/orders/anything").exchange().expectStatus().isEqualTo(503);

        assertThat(orderService.hits("/api/orders/down")).isEqualTo(hitsWhenOpened);
        assertThat(orderService.hits("/api/orders/anything")).as("open circuit short-circuits every call").isZero();
    }
}
