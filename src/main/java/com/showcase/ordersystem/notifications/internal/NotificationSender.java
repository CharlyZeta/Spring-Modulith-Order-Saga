package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.notifications.NotificationMessage;

/**
 * Outbound port: delivers a notification to the message broker.
 * One adapter per broker, selected with {@code app.messaging.broker}.
 * Implementations must throw when delivery fails so the event publication stays incomplete and is resubmitted.
 * Adapters are wrapped by the "broker" Retry (transient errors) and CircuitBreaker (sustained outage: fail fast).
 */
public interface NotificationSender {

    void send(NotificationMessage message);
}
