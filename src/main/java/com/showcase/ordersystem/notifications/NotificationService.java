package com.showcase.ordersystem.notifications;

import com.showcase.ordersystem.notifications.internal.NotificationSender;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Public API of the Notifications module.
 * Listens to OrderCompletedEvent and hands the notification to the configured broker adapter.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private final NotificationSender notificationSender;

    /**
     * Broker failures propagate on purpose: the event publication stays incomplete in the
     * registry and is republished on restart instead of the notification being silently lost.
     */
    @ApplicationModuleListener
    void onOrderCompleted(OrderCompletedEvent event) {
        log.info("Received order completed event for order: {}", event.orderId());

        notificationSender.send(new NotificationMessage(
                event.customerId(),
                event.customerEmail(),
                "Order Confirmation",
                String.format(
                        "Your order %s has been successfully completed and will be shipped soon!",
                        event.orderId()
                ),
                Instant.now()
        ));
        log.info("Notification sent for customer: {}", event.customerEmail());
    }
}
