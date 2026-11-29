package com.showcase.ordersystem.notifications;

import com.showcase.ordersystem.notifications.internal.NotificationSender;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock
    private NotificationSender notificationSender;

    @InjectMocks
    private NotificationService notificationService;

    private final OrderCompletedEvent event = new OrderCompletedEvent(
            "order-1", "CUST-1", "customer@test.com", List.of(), Instant.now());

    @Test
    void shouldSendNotificationThroughThePort() {
        notificationService.onOrderCompleted(event);

        ArgumentCaptor<NotificationMessage> messageCaptor = ArgumentCaptor.forClass(NotificationMessage.class);
        verify(notificationSender).send(messageCaptor.capture());

        NotificationMessage message = messageCaptor.getValue();
        assertThat(message.customerId()).isEqualTo("CUST-1");
        assertThat(message.recipientEmail()).isEqualTo("customer@test.com");
        assertThat(message.subject()).isEqualTo("Order Confirmation");
        assertThat(message.body()).contains("order-1");
    }

    @Test
    void brokerFailurePropagatesSoThePublicationIsRetried() {
        doThrow(new IllegalStateException("broker down")).when(notificationSender).send(any());

        assertThatThrownBy(() -> notificationService.onOrderCompleted(event))
                .isInstanceOf(IllegalStateException.class);
    }
}
