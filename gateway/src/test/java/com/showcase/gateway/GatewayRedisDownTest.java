package com.showcase.gateway;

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

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class GatewayRedisDownTest {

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
    void redisOutageFailsOpenFastInsteadOfBlockingTraffic() {
        client.get().uri("/api/orders").exchange().expectStatus().isOk();

        redis.stop();

        long start = System.nanoTime();
        client.mutate().responseTimeout(Duration.ofSeconds(10)).build()
                .get().uri("/api/orders").exchange().expectStatus().isOk();
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(elapsed).as("limiter skipped quickly, not after the 60s Lettuce default").isLessThan(Duration.ofSeconds(3));
    }
}
