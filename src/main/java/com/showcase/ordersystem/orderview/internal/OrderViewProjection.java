package com.showcase.ordersystem.orderview.internal;

import com.showcase.ordersystem.shared.InventoryReservedEvent;
import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

/**
 * Projects domain events into {@link OrderView} documents.
 * Every handler is an upsert with $set / $addToSet: replaying an event changes nothing,
 * and any event can create the document if it arrives before OrderCreatedEvent.
 */
@Component
@ConditionalOnProperty(name = "app.read-model.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
@Slf4j
class OrderViewProjection {

    private final MongoTemplate mongoTemplate;

    /** Read side down must not stop the write side from starting, so a failure here only warns. */
    @EventListener(ApplicationReadyEvent.class)
    void ensureIndexes() {
        try {
            mongoTemplate.indexOps(OrderView.class)
                    .ensureIndex(new Index().on("customerId", Sort.Direction.ASC).on("createdAt", Sort.Direction.DESC));
        } catch (RuntimeException e) {
            log.warn("Could not create order_views indexes (MongoDB unavailable?): {}", e.getMessage());
        }
    }

    @ApplicationModuleListener
    void on(OrderCreatedEvent event) {
        Update update = new Update()
                .set("customerId", event.customerId())
                .set("totalAmount", event.totalAmount())
                .set("items", event.items().stream()
                        .map(item -> new OrderView.Item(item.productId(), item.quantity(), item.unitPrice()))
                        .toList())
                .set("createdAt", event.timestamp());
        upsert(event.orderId(), update, new OrderView.StatusChange("PENDING", event.timestamp(), null));
    }

    @ApplicationModuleListener
    void on(InventoryReservedEvent event) {
        OrderView.StatusChange change = event.success()
                ? new OrderView.StatusChange("INVENTORY_RESERVED", event.timestamp(), null)
                : new OrderView.StatusChange("CANCELLED", event.timestamp(), event.failureReason());
        upsert(event.orderId(), new Update(), change);
    }

    @ApplicationModuleListener
    void on(OrderCompletedEvent event) {
        upsert(event.orderId(), new Update(), new OrderView.StatusChange("COMPLETED", event.timestamp(), null));
    }

    @ApplicationModuleListener
    void on(OrderCancelledEvent event) {
        upsert(event.orderId(), new Update(),
                new OrderView.StatusChange("CANCELLED", event.timestamp(), "Cancelled by customer"));
    }

    private void upsert(String orderId, Update update, OrderView.StatusChange change) {
        mongoTemplate.upsert(Query.query(Criteria.where("_id").is(orderId)),
                update.addToSet("timeline", change), OrderView.class);
        log.debug("Projected {} for order {}", change.status(), orderId);
    }
}
