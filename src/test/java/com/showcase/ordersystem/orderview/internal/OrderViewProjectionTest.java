package com.showcase.ordersystem.orderview.internal;

import com.showcase.ordersystem.inventory.InventoryService;
import com.showcase.ordersystem.orders.OrderService;
import com.showcase.ordersystem.shared.InventoryReservedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "app.read-model.enabled=true",
        // re-enable the MongoDB auto-configuration the test profile excludes
        "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.kafka.KafkaAutoConfiguration"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Testcontainers
class OrderViewProjectionTest {

    @Container
    @ServiceConnection
    static MongoDBContainer mongo = new MongoDBContainer("mongo:7.0");

    @Autowired MockMvc mockMvc;
    @Autowired OrderService orderService;
    @Autowired InventoryService inventoryService;
    @Autowired OrderViewProjection projection;
    @Autowired OrderViewRepository repository;

    @Test
    void projectsTheWholeSagaAndServesItFromTheReadSide() throws Exception {
        String productId = "PV-" + UUID.randomUUID().toString().substring(0, 8); // column is VARCHAR(36)
        String customerId = "CUST-VIEW-" + UUID.randomUUID();
        inventoryService.initializeInventory(productId, "View Product", 10);

        String orderId = orderService.createOrder(new OrderService.CreateOrderRequest(customerId, "view@test.com",
                List.of(new OrderService.CreateOrderRequest.OrderItemRequest(productId, "View Product", 2, new BigDecimal("50.00")))));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mockMvc.perform(get("/api/order-views/{id}", orderId))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("INVENTORY_RESERVED")));

        orderService.confirmOrder(orderId);

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                mockMvc.perform(get("/api/order-views/{id}", orderId))
                        .andExpect(jsonPath("$.status").value("COMPLETED"))
                        .andExpect(jsonPath("$.customerId").value(customerId))
                        .andExpect(jsonPath("$.items[0].productId").value(productId))
                        .andExpect(jsonPath("$.timeline[*].status").value(contains("PENDING", "INVENTORY_RESERVED", "COMPLETED"))));

        mockMvc.perform(get("/api/order-views").param("customerId", customerId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].orderId").value(orderId));
    }

    @Test
    void toleratesOutOfOrderAndDuplicatedEvents() {
        String orderId = "order-ooo-" + UUID.randomUUID();
        Instant created = Instant.parse("2026-11-28T10:00:00Z");
        OrderCreatedEvent createdEvent = new OrderCreatedEvent(orderId, "CUST-OOO",
                List.of(new OrderCreatedEvent.OrderItem("P1", 1, BigDecimal.TEN)), BigDecimal.TEN, created);
        InventoryReservedEvent reservedEvent = new InventoryReservedEvent(orderId, "r1", true, null, created.plusSeconds(1));

        // Bypass the @Async proxy so each event is applied synchronously, in this exact order:
        // reservation before creation, then creation delivered twice (at-least-once)
        OrderViewProjection direct = AopTestUtils.getUltimateTargetObject(projection);
        direct.on(reservedEvent);
        direct.on(createdEvent);
        direct.on(createdEvent);

        OrderView view = repository.findById(orderId).orElseThrow();
        assertThat(view.customerId()).isEqualTo("CUST-OOO");
        assertThat(view.currentStatus()).isEqualTo("INVENTORY_RESERVED");
        assertThat(view.timeline()).hasSize(2);
    }

    @Test
    void unknownOrderIs404() throws Exception {
        mockMvc.perform(get("/api/order-views/{id}", "missing")).andExpect(status().isNotFound());
    }
}
