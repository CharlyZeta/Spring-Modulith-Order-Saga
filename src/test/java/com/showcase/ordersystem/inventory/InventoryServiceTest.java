package com.showcase.ordersystem.inventory;

import com.showcase.ordersystem.inventory.internal.InventoryItem;
import com.showcase.ordersystem.inventory.internal.InventoryRepository;
import com.showcase.ordersystem.inventory.internal.InventoryReservation;
import com.showcase.ordersystem.inventory.internal.InventoryReservationRepository;
import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import com.showcase.ordersystem.shared.InventoryReservedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryServiceTest {

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Mock
    private InventoryReservationRepository reservationRepository;

    @InjectMocks
    private InventoryService inventoryService;

    @Test
    void shouldReserveInventorySuccessfully() {
        // Arrange
        String productId = "PROD-1";
        InventoryItem item = InventoryItem.builder()
                .productId(productId)
                .availableQuantity(10)
                .reservedQuantity(0)
                .build();

        OrderCreatedEvent event = new OrderCreatedEvent(
                "order-1", "CUST-1",
                List.of(new OrderCreatedEvent.OrderItem(productId, 2, new BigDecimal("100.00"))),
                new BigDecimal("200.00"), Instant.now()
        );

        when(inventoryRepository.findByProductId(productId)).thenReturn(Optional.of(item));

        // Act
        inventoryService.onOrderCreated(event);

        // Assert
        verify(inventoryRepository).save(item);
        assertThat(item.getAvailableQuantity()).isEqualTo(8);
        assertThat(item.getReservedQuantity()).isEqualTo(2);

        ArgumentCaptor<InventoryReservedEvent> eventCaptor = ArgumentCaptor.forClass(InventoryReservedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().success()).isTrue();
    }

    @Test
    void shouldFailReservationWhenStockInsufficient() {
        // Arrange
        String productId = "PROD-1";
        InventoryItem item = InventoryItem.builder()
                .productId(productId)
                .availableQuantity(1)
                .reservedQuantity(0)
                .build();

        OrderCreatedEvent event = new OrderCreatedEvent(
                "order-1", "CUST-1",
                List.of(new OrderCreatedEvent.OrderItem(productId, 5, new BigDecimal("100.00"))),
                new BigDecimal("500.00"), Instant.now()
        );

        when(inventoryRepository.findByProductId(productId)).thenReturn(Optional.of(item));

        // Act
        inventoryService.onOrderCreated(event);

        // Assert
        verify(inventoryRepository, never()).save(any());
        
        ArgumentCaptor<InventoryReservedEvent> eventCaptor = ArgumentCaptor.forClass(InventoryReservedEvent.class);
        verify(eventPublisher).publishEvent(eventCaptor.capture());
        assertThat(eventCaptor.getValue().success()).isFalse();
        assertThat(eventCaptor.getValue().failureReason()).contains("Insufficient stock");
    }

    @Test
    void reservationRunsInRequiresNewTransaction() {
        OrderCreatedEvent event = new OrderCreatedEvent(
                "order-1", "CUST-1", List.of(), BigDecimal.ZERO, Instant.now());

        inventoryService.onOrderCreated(event);

        ArgumentCaptor<TransactionDefinition> definition = ArgumentCaptor.forClass(TransactionDefinition.class);
        verify(transactionManager).getTransaction(definition.capture());
        assertThat(definition.getValue().getPropagationBehavior())
                .isEqualTo(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Test
    void redeliveredOrderCreatedIsIgnored() {
        when(reservationRepository.existsById("order-1")).thenReturn(true);

        inventoryService.onOrderCreated(new OrderCreatedEvent("order-1", "CUST-1",
                List.of(new OrderCreatedEvent.OrderItem("PROD-1", 2, BigDecimal.TEN)), BigDecimal.TEN, Instant.now()));

        verifyNoInteractions(inventoryRepository, eventPublisher);
    }

    @Test
    void failedReservationIsRecordedSoARedeliveryCannotReserveLater() {
        when(inventoryRepository.findByProductId("PROD-1")).thenReturn(Optional.empty());

        inventoryService.onOrderCreated(new OrderCreatedEvent("order-2", "CUST-1",
                List.of(new OrderCreatedEvent.OrderItem("PROD-1", 2, BigDecimal.TEN)), BigDecimal.TEN, Instant.now()));

        ArgumentCaptor<InventoryReservation> saved = ArgumentCaptor.forClass(InventoryReservation.class);
        verify(reservationRepository).save(saved.capture());
        assertThat(saved.getValue().getStatus()).isEqualTo(InventoryReservation.Status.FAILED);
    }

    @Test
    void cancelOrCompleteWithoutAnActiveReservationTouchesNoStock() {
        InventoryReservation released = new InventoryReservation("order-3", InventoryReservation.Status.RELEASED);
        when(reservationRepository.findById("order-3")).thenReturn(Optional.of(released));

        inventoryService.onOrderCancelled(new OrderCancelledEvent("order-3",
                List.of(new OrderCancelledEvent.OrderItem("PROD-1", 2)), Instant.now()));
        inventoryService.onOrderCompleted(new OrderCompletedEvent("order-3", "CUST-1", "c@test.com",
                List.of(new OrderCompletedEvent.OrderItem("PROD-1", 2)), Instant.now()));

        verifyNoInteractions(inventoryRepository);
        assertThat(released.getStatus()).isEqualTo(InventoryReservation.Status.RELEASED);
    }
}
