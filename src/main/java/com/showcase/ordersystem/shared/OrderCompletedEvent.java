package com.showcase.ordersystem.shared;

import java.time.Instant;
import java.util.List;

/**
 * Domain event published when a reserved order is confirmed.
 * Triggers consumption of the reserved stock and the customer notification.
 */
public record OrderCompletedEvent(
    String orderId,
    String customerId,
    String customerEmail,
    List<OrderItem> items,
    Instant timestamp
) {
    public record OrderItem(
        String productId,
        int quantity
    ) {}
}
