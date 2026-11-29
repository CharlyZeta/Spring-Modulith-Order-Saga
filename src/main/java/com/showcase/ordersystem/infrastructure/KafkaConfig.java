package com.showcase.ordersystem.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.kafka.DefaultKafkaProducerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.support.serializer.JsonSerializer;

/**
 * Kafka infrastructure, active only with {@code app.messaging.broker=kafka} (profile "kafka").
 */
@Configuration
@ConditionalOnProperty(name = "app.messaging.broker", havingValue = "kafka")
public class KafkaConfig {

    public static final String NOTIFICATIONS_TOPIC = "notifications.email";

    @Bean
    public NewTopic notificationsTopic() {
        return TopicBuilder.name(NOTIFICATIONS_TOPIC).partitions(3).replicas(1).build();
    }

    /** Same JSON as the RabbitMQ adapter: Spring's ObjectMapper (ISO-8601 dates) and no Java type headers. */
    @Bean
    @SuppressWarnings({"rawtypes", "unchecked"})
    public DefaultKafkaProducerFactoryCustomizer jsonValueSerializer(ObjectMapper objectMapper) {
        return factory -> factory.setValueSerializer(new JsonSerializer(objectMapper).noTypeInfo());
    }
}
