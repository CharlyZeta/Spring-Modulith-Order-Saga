package com.showcase.ordersystem.notifications.internal;

import com.showcase.ordersystem.infrastructure.KafkaConfig;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles({"test", "kafka"})
@Testcontainers
class KafkaNotificationSenderTest {

    @Container
    @ServiceConnection
    static KafkaContainer kafka = new KafkaContainer("apache/kafka-native:3.8.0");

    @Autowired
    NotificationSender sender;

    @Test
    void kafkaProfileSendsTheSameContractThroughKafka() throws Exception {
        assertThat(sender).isInstanceOf(KafkaNotificationSender.class);

        sender.send(NotificationContract.SAMPLE);

        ConsumerRecord<String, byte[]> record = pollOne();
        assertThat(record.key()).isEqualTo(NotificationContract.SAMPLE.customerId());
        assertThat(record.headers().lastHeader("__TypeId__")).as("no Java type leaks into the contract").isNull();
        NotificationContract.assertMatches(record.value());
    }

    private ConsumerRecord<String, byte[]> pollOne() {
        Map<String, Object> props = Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "contract-test",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest",
                ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class,
                ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, ByteArrayDeserializer.class);
        try (KafkaConsumer<String, byte[]> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(KafkaConfig.NOTIFICATIONS_TOPIC));
            Instant deadline = Instant.now().plusSeconds(20);
            while (Instant.now().isBefore(deadline)) {
                for (ConsumerRecord<String, byte[]> record : consumer.poll(Duration.ofMillis(500))) {
                    return record;
                }
            }
        }
        throw new AssertionError("No record on " + KafkaConfig.NOTIFICATIONS_TOPIC);
    }
}
