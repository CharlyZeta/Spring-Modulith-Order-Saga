package com.showcase.ordersystem.orders;

/**
 * Thrown when an order state transition is not allowed
 * (e.g. cancelling while the reservation is in progress, or confirming a cancelled order).
 */
public class OrderStateConflictException extends RuntimeException {

    public OrderStateConflictException(String orderId, String status, String action) {
        super(String.format("Order %s cannot be %s in status %s", orderId, action, status));
    }
}
