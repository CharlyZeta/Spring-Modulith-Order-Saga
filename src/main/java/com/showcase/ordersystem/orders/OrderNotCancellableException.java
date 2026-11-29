package com.showcase.ordersystem.orders;

/**
 * Thrown when an order cannot be cancelled in its current state
 * (e.g. inventory reservation still in progress).
 */
public class OrderNotCancellableException extends RuntimeException {

    public OrderNotCancellableException(String orderId, String status) {
        super(String.format("Order %s cannot be cancelled in status %s", orderId, status));
    }
}
