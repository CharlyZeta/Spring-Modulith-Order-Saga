package com.showcase.ordersystem;

import com.showcase.ordersystem.inventory.InventoryService;
import com.showcase.ordersystem.orders.OrderService;
import com.showcase.ordersystem.orders.internal.OrderStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
@ActiveProfiles("test")
class OrderFlowIntegrationTest {

    @Autowired
    OrderService orderService;

    @Autowired
    InventoryService inventoryService;

    @Autowired
    org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        // Clean up database before each test to ensure isolation
        jdbcTemplate.execute("DELETE FROM order_items");
        jdbcTemplate.execute("DELETE FROM orders");
        jdbcTemplate.execute("DELETE FROM inventory_items");
        jdbcTemplate.execute("DELETE FROM event_publication");

        // Initialize inventory before each test
        inventoryService.initializeInventory("PROD-1", "Test Product", 10);
    }

    @Test
    void shouldCompleteFullOrderFlow() {
        // 1. Create order
        OrderService.CreateOrderRequest request = new OrderService.CreateOrderRequest(
                "CUST-1",
                "customer@test.com",
                List.of(new OrderService.CreateOrderRequest.OrderItemRequest(
                        "PROD-1", "Test Product", 2, new BigDecimal("100.00")))
        );

        String orderId = orderService.createOrder(request);

        // 2. Wait for the reservation (asynchronous saga)
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
                assertThat(orderService.findOrderById(orderId).orElseThrow().status())
                        .isEqualTo(OrderStatus.INVENTORY_RESERVED.name()));

        InventoryService.InventoryStatus reserved = inventoryService.getInventoryStatus("PROD-1");
        assertThat(reserved.availableQuantity()).isEqualTo(8);
        assertThat(reserved.reservedQuantity()).isEqualTo(2);

        // 3. Confirm: the reservation is consumed (sold)
        orderService.confirmOrder(orderId);

        assertThat(orderService.findOrderById(orderId).orElseThrow().status()).isEqualTo(OrderStatus.COMPLETED.name());
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            InventoryService.InventoryStatus sold = inventoryService.getInventoryStatus("PROD-1");
            assertThat(sold.availableQuantity()).isEqualTo(8);
            assertThat(sold.reservedQuantity()).isZero();
        });
    }

    @Test
    void shouldCancelOrderWhenInventoryIsInsufficient() {
        // 1. Create order with too much quantity
        OrderService.CreateOrderRequest request = new OrderService.CreateOrderRequest(
                "CUST-2",
                "customer2@test.com",
                List.of(new OrderService.CreateOrderRequest.OrderItemRequest(
                        "PROD-1", "Test Product", 15, new BigDecimal("100.00")))
        );

        orderService.createOrder(request);

        // 2. Wait for cancellation
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            var orders = orderService.getOrdersByCustomer("CUST-2", org.springframework.data.domain.Pageable.unpaged());
            assertThat(orders.getContent()).isNotEmpty();
            assertThat(orders.getContent().get(0).status()).isEqualTo(OrderStatus.CANCELLED.name());
        });

        // 3. Verify inventory unchanged
        InventoryService.InventoryStatus inventory = inventoryService.getInventoryStatus("PROD-1");
        assertThat(inventory.availableQuantity()).isEqualTo(10);
        assertThat(inventory.reservedQuantity()).isEqualTo(0);
    }
}
