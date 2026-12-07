package com.showcase.ordersystem.inventory;

import com.showcase.ordersystem.inventory.internal.InventoryItem;
import com.showcase.ordersystem.inventory.internal.InventoryRepository;
import com.showcase.ordersystem.inventory.internal.InventoryReservation;
import com.showcase.ordersystem.inventory.internal.InventoryReservationRepository;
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
    private final InventoryReservationRepository reservationRepository;
    private final ApplicationEventPublisher eventPublisher;
    // Own template: mutating the shared TransactionTemplate bean would leak REQUIRES_NEW to every other user
    private final TransactionTemplate reservationTx;

    public InventoryService(InventoryRepository inventoryRepository,
                            InventoryReservationRepository reservationRepository,
                            ApplicationEventPublisher eventPublisher,
                            PlatformTransactionManager transactionManager) {
        this.inventoryRepository = inventoryRepository;
        this.reservationRepository = reservationRepository;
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
        if (reservationRepository.existsById(event.orderId())) {
            // Redelivery: the first delivery already reserved (or failed) and published its result
            log.info("Order {} already processed by inventory, ignoring duplicate OrderCreatedEvent", event.orderId());
            return;
        }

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
                reservationRepository.save(new InventoryReservation(event.orderId(), InventoryReservation.Status.RESERVED));
            });
            
            // If successful, publish success
            publishSuccess(event.orderId(), reservationId);

        } catch (InsufficientInventoryException e) {
            fail(event.orderId(), reservationId, e.getMessage());
        } catch (EntityNotFoundException e) {
            log.error("Validation error for order {}: {}", event.orderId(), e.getMessage());
            fail(event.orderId(), reservationId, e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error reserving inventory for order: {}", event.orderId(), e);
            fail(event.orderId(), reservationId, "Internal error: " + e.getMessage());
        }
    }

    /**
     * Records the failure too: otherwise a redelivery could reserve stock later
     * for an order the saga already cancelled.
     */
    private void fail(String orderId, String reservationId, String reason) {
        reservationRepository.save(new InventoryReservation(orderId, InventoryReservation.Status.FAILED));
        publishFailure(orderId, reservationId, reason);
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
        if (!settle(event.orderId(), InventoryReservation.Status.RELEASED)) {
            return;
        }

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
        if (!settle(event.orderId(), InventoryReservation.Status.COMMITTED)) {
            return;
        }

        event.items().forEach(item -> inventoryRepository.findByProductId(item.productId()).ifPresent(inventoryItem -> {
            inventoryItem.commitReservation(item.quantity());
            inventoryRepository.save(inventoryItem);
        }));
    }

    /**
     * Moves an active reservation to its final state, in the same transaction as the stock change.
     * Returns false (do nothing) when there is no RESERVED row: duplicate event or never reserved.
     */
    private boolean settle(String orderId, InventoryReservation.Status target) {
        return reservationRepository.findById(orderId)
                .filter(reservation -> reservation.getStatus() == InventoryReservation.Status.RESERVED)
                .map(reservation -> {
                    reservation.setStatus(target);
                    reservationRepository.save(reservation);
                    return true;
                })
                .orElseGet(() -> {
                    log.info("Order {} has no active reservation, skipping {} (duplicate event)", orderId, target);
                    return false;
                });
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
