package com.showcase.ordersystem.notifications;

import java.time.Instant;

/**
 * Integration contract sent to the external notification service.
 * Serialized as the same JSON whichever broker carries it (RabbitMQ or Kafka).
 */
public record NotificationMessage(
        String customerId,
        String recipientEmail,
        String subject,
        String body,
        Instant timestamp
) {}
