package com.showcase.ordersystem.inventory;

import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Every inventory listener receives its event twice (at-least-once delivery) against the real database. */
@SpringBootTest
@ActiveProfiles("test")
class InventoryIdempotencyTest {

    @Autowired
    InventoryService inventoryService;

    @Autowired
    TransactionTemplate tx;

    InventoryService direct;
    String productId;
    String orderId;

    @BeforeEach
    void setUp() {
        // Bypass the @Async listener proxy so each delivery is applied synchronously, in order
        direct = AopTestUtils.getUltimateTargetObject(inventoryService);
        productId = "PI-" + UUID.randomUUID().toString().substring(0, 8);
        orderId = "order-idem-" + UUID.randomUUID();
        inventoryService.initializeInventory(productId, "Idempotent Product", 10);
    }

    private OrderCreatedEvent created(int quantity) {
        return new OrderCreatedEvent(orderId, "CUST-I",
                List.of(new OrderCreatedEvent.OrderItem(productId, quantity, BigDecimal.TEN)), BigDecimal.TEN, Instant.now());
    }

    // The listener proxy normally opens this transaction (@ApplicationModuleListener)
    private void cancel(OrderCancelledEvent event) {
        tx.executeWithoutResult(status -> direct.onOrderCancelled(event));
    }

    private void complete(OrderCompletedEvent event) {
        tx.executeWithoutResult(status -> direct.onOrderCompleted(event));
    }

    private InventoryService.InventoryStatus stock() {
        return inventoryService.getInventoryStatus(productId);
    }

    @Test
    void duplicateOrderCreatedReservesOnce() {
        direct.onOrderCreated(created(3));
        direct.onOrderCreated(created(3));

        assertThat(stock().availableQuantity()).isEqualTo(7);
        assertThat(stock().reservedQuantity()).isEqualTo(3);
    }

    @Test
    void duplicateCancellationReleasesOnce() {
        direct.onOrderCreated(created(3));
        OrderCancelledEvent cancelled = new OrderCancelledEvent(orderId,
                List.of(new OrderCancelledEvent.OrderItem(productId, 3)), Instant.now());

        cancel(cancelled);
        cancel(cancelled);

        assertThat(stock().availableQuantity()).isEqualTo(10);
        assertThat(stock().reservedQuantity()).isZero();
    }

    @Test
    void duplicateCompletionCommitsOnceAndCannotBeReleasedAfterwards() {
        direct.onOrderCreated(created(3));
        OrderCompletedEvent completed = new OrderCompletedEvent(orderId, "CUST-I", "i@test.com",
                List.of(new OrderCompletedEvent.OrderItem(productId, 3)), Instant.now());

        complete(completed);
        complete(completed);
        cancel(new OrderCancelledEvent(orderId,
                List.of(new OrderCancelledEvent.OrderItem(productId, 3)), Instant.now()));

        assertThat(stock().availableQuantity()).isEqualTo(7);
        assertThat(stock().reservedQuantity()).isZero();
    }

    @Test
    void redeliveryAfterAFailedReservationDoesNotReserveLater() {
        direct.onOrderCreated(created(50)); // fails: only 10 in stock, saga cancels the order
        inventoryService.initializeInventory(productId + "-x", "unrelated", 1);

        direct.onOrderCreated(created(5)); // same order redelivered; would fit now, must still be ignored

        assertThat(stock().availableQuantity()).isEqualTo(10);
        assertThat(stock().reservedQuantity()).isZero();
    }
}
