package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.notifications.NotificationMessage;

/**
 * Outbound port: delivers a notification to the message broker.
 * One adapter per broker, selected with {@code app.messaging.broker}.
 * Implementations must throw when delivery fails so the event publication stays incomplete and is retried.
 */
public interface NotificationSender {

    void send(NotificationMessage message);
}
