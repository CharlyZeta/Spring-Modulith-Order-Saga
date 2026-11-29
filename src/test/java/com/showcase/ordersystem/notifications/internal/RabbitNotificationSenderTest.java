package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.infrastructure.RabbitMQConfig;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Testcontainers
class RabbitNotificationSenderTest {

    @Container
    @ServiceConnection
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3.13-management-alpine");

    @Autowired
    NotificationSender sender;

    @Autowired
    RabbitTemplate rabbitTemplate;

    @Test
    void defaultProfileSendsTheContractThroughRabbitMQ() throws Exception {
        assertThat(sender).isInstanceOf(RabbitNotificationSender.class);

        sender.send(NotificationContract.SAMPLE);

        Message message = rabbitTemplate.receive(RabbitMQConfig.EMAIL_QUEUE, 10_000);
        assertThat(message).isNotNull();
        NotificationContract.assertMatches(message.getBody());
    }
}
