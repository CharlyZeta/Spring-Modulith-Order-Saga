package com.showcase.ordersystem.inventory;

import com.showcase.ordersystem.inventory.internal.InventoryItem;
import com.showcase.ordersystem.inventory.internal.InventoryRepository;
import com.showcase.ordersystem.shared.InventoryReservedEvent;
import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;

/**
 * Public API of the Inventory module.
 * Listens to OrderCreatedEvent and manages inventory reservations.
 */
@Service
@Slf4j
public class InventoryService {

    private final InventoryRepository inventoryRepository;
    private final ApplicationEventPublisher eventPublisher;
    // Own template: mutating the shared TransactionTemplate bean would leak REQUIRES_NEW to every other user
    private final TransactionTemplate reservationTx;

    public InventoryService(InventoryRepository inventoryRepository,
                            ApplicationEventPublisher eventPublisher,
                            PlatformTransactionManager transactionManager) {
        this.inventoryRepository = inventoryRepository;
        this.eventPublisher = eventPublisher;
        this.reservationTx = new TransactionTemplate(transactionManager);
        this.reservationTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Listens to OrderCreatedEvent from the Orders module.
     * Attempts to reserve inventory and publishes the result.
     * 
     * This demonstrates asynchronous inter-module communication via domain events.
     */
    @ApplicationModuleListener
    public void onOrderCreated(OrderCreatedEvent event) {
        log.info("Received order created event for order: {}", event.orderId());

        String reservationId = UUID.randomUUID().toString();
        
        try {
            // Reserve in its own transaction so a rollback does not discard the failure event below
            reservationTx.executeWithoutResult(status -> {
                for (OrderCreatedEvent.OrderItem item : event.items()) {
                    InventoryItem inventoryItem = inventoryRepository
                            .findByProductId(item.productId())
                            .orElseThrow(() -> new EntityNotFoundException(
                                    "Product not found: " + item.productId()
                            ));

                    if (!inventoryItem.canReserve(item.quantity())) {
                        log.warn("Insufficient stock for product {} in order {}", item.productId(), event.orderId());
                        throw new InsufficientInventoryException(
                                item.productId(), item.quantity(), inventoryItem.getAvailableQuantity()
                        );
                    }

                    inventoryItem.reserve(item.quantity());
                    inventoryRepository.save(inventoryItem);
                    
                    log.info("Reserved {} units of product {} for order {}",
                            item.quantity(), item.productId(), event.orderId());
                }
            });
            
            // If successful, publish success
            publishSuccess(event.orderId(), reservationId);

        } catch (InsufficientInventoryException e) {
            publishFailure(event.orderId(), reservationId, e.getMessage());
        } catch (EntityNotFoundException e) {
            log.error("Validation error for order {}: {}", event.orderId(), e.getMessage());
            publishFailure(event.orderId(), reservationId, e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error reserving inventory for order: {}", event.orderId(), e);
            publishFailure(event.orderId(), reservationId, "Internal error: " + e.getMessage());
        }
    }

    private void publishSuccess(String orderId, String reservationId) {
        InventoryReservedEvent reservedEvent = new InventoryReservedEvent(
                orderId, reservationId, true, null, Instant.now()
        );
        eventPublisher.publishEvent(reservedEvent);
        log.info("Published SUCCESS inventory reserved event for order: {}", orderId);
    }

    private void publishFailure(String orderId, String reservationId, String reason) {
        InventoryReservedEvent reservedEvent = new InventoryReservedEvent(
                orderId, reservationId, false, reason, Instant.now()
        );
        eventPublisher.publishEvent(reservedEvent);
        log.info("Published FAILURE inventory reserved event for order: {}", orderId);
    }

    /**
     * Listens to OrderCancelledEvent and releases reserved inventory.
     * This is a compensating transaction (Saga pattern).
     */
    @ApplicationModuleListener
    void onOrderCancelled(OrderCancelledEvent event) {
        log.info("Received order cancelled event for order: {}. Releasing inventory.", event.orderId());

        event.items().forEach(item -> {
            inventoryRepository.findByProductId(item.productId()).ifPresent(inventoryItem -> {
                inventoryItem.release(item.quantity());
                inventoryRepository.save(inventoryItem);
                log.info("Released {} units of product {} for order {}", 
                        item.quantity(), item.productId(), event.orderId());
            });
        });
    }

    /**
     * Listens to OrderCompletedEvent: the confirmed reservation is consumed (stock sold).
     */
    @ApplicationModuleListener
    void onOrderCompleted(OrderCompletedEvent event) {
        log.info("Received order completed event for order: {}. Committing reservation.", event.orderId());

        event.items().forEach(item -> inventoryRepository.findByProductId(item.productId()).ifPresent(inventoryItem -> {
            inventoryItem.commitReservation(item.quantity());
            inventoryRepository.save(inventoryItem);
        }));
    }

    /**
     * Initialize inventory for testing purposes.
     */
    @Transactional
    public void initializeInventory(String productId, String productName, int quantity) {
        InventoryItem item = InventoryItem.builder()
                .productId(productId)
                .productName(productName)
                .availableQuantity(quantity)
                .reservedQuantity(0)
                .build();
        inventoryRepository.save(item);
        log.info("Initialized inventory: {} with {} units", productName, quantity);
    }

    @Transactional(readOnly = true)
    public InventoryStatus getInventoryStatus(String productId) {
        return inventoryRepository.findByProductId(productId)
                .map(item -> new InventoryStatus(
                        item.getProductId(),
                        item.getProductName(),
                        item.getAvailableQuantity(),
                        item.getReservedQuantity()
                ))
                .orElseThrow(() -> new EntityNotFoundException("Product not found: " + productId));
    }

    public record InventoryStatus(
            String productId,
            String productName,
            int availableQuantity,
            int reservedQuantity
    ) {}
}
