package com.showcase.ordersystem.infrastructure;

import com.showcase.ordersystem.notifications.NotificationMessage;
import com.showcase.ordersystem.notifications.internal.NotificationSender;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "app.events.resubmit.enabled=true",
        "app.events.resubmit.older-than=0s",
        // never fires on its own during the test; the test triggers it
        "app.events.resubmit.interval-ms=3600000"
})
@ActiveProfiles("test")
class IncompletePublicationResubmitterTest {

    @MockitoBean
    NotificationSender notificationSender;

    @Autowired IncompletePublicationResubmitter resubmitter;
    @Autowired ApplicationEventPublisher events;
    @Autowired TransactionTemplate tx;
    @Autowired JdbcTemplate jdbc;

    @Test
    void failedNotificationIsDeliveredOnResubmissionWithoutRestart() {
        String orderId = "resubmit-" + UUID.randomUUID();
        doThrow(new IllegalStateException("broker down")).doNothing().when(notificationSender).send(any());

        tx.executeWithoutResult(status -> events.publishEvent(
                new OrderCompletedEvent(orderId, "CUST-R", "r@test.com", List.of(), Instant.now())));

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            verify(notificationSender, times(1)).send(forOrder(orderId));
            assertThat(incompleteNotifications(orderId)).isEqualTo(1);
        });

        resubmitter.resubmit();

        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            verify(notificationSender, times(2)).send(forOrder(orderId));
            assertThat(incompleteNotifications(orderId)).isZero();
        });
    }

    // The H2 db is shared: resubmit() also replays other test classes' leftovers, so match this order only
    private static NotificationMessage forOrder(String orderId) {
        return argThat(message -> message != null && message.body().contains(orderId));
    }

    private int incompleteNotifications(String orderId) {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM event_publication
                WHERE completion_date IS NULL AND listener_id LIKE '%NotificationService%' AND serialized_event LIKE ?
                """, Integer.class, "%" + orderId + "%");
    }
}
