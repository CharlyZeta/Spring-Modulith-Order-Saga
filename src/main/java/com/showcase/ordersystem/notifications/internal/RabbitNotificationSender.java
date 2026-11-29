package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.infrastructure.RabbitMQConfig;
import com.showcase.ordersystem.notifications.NotificationMessage;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.messaging.broker", havingValue = "rabbitmq", matchIfMissing = true)
@RequiredArgsConstructor
class RabbitNotificationSender implements NotificationSender {

    private final RabbitTemplate rabbitTemplate;

    @Override
    @Retry(name = "broker")
    @CircuitBreaker(name = "broker")
    public void send(NotificationMessage message) {
        // shortcut: no publisher confirms, so a message the broker drops after accepting it goes unnoticed; enable confirms if delivery must be guaranteed
        rabbitTemplate.convertAndSend(RabbitMQConfig.NOTIFICATIONS_EXCHANGE, RabbitMQConfig.EMAIL_ROUTING_KEY, message);
    }
}
