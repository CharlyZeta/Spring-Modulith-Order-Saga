package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.infrastructure.KafkaConfig;
import com.showcase.ordersystem.notifications.NotificationMessage;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Component
@ConditionalOnProperty(name = "app.messaging.broker", havingValue = "kafka")
@RequiredArgsConstructor
class KafkaNotificationSender implements NotificationSender {

    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final KafkaTemplate<String, NotificationMessage> kafkaTemplate;

    @Override
    @Retry(name = "broker")
    @CircuitBreaker(name = "broker")
    public void send(NotificationMessage message) {
        try {
            // Keyed by customer so one customer's notifications keep their order within a partition.
            // Wait for the ack: a fire-and-forget send would hide failures from the event registry.
            kafkaTemplate.send(KafkaConfig.NOTIFICATIONS_TOPIC, message.customerId(), message)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while sending notification to Kafka", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not send notification to Kafka", e);
        }
    }
}
