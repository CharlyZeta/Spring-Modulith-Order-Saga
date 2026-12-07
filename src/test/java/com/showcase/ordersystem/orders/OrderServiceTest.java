package com.showcase.ordersystem.orders;

import com.showcase.ordersystem.orders.internal.Order;
import com.showcase.ordersystem.orders.internal.OrderRepository;
import com.showcase.ordersystem.orders.internal.OrderStatus;
import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import jakarta.persistence.EntityNotFoundException;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@lombok.extern.slf4j.Slf4j
class OrderServiceTest {

    @Mock
    private OrderRepository orderRepository;
    
    @Mock
    private ApplicationEventPublisher eventPublisher;
    
    @Mock
    private MeterRegistry meterRegistry;
    
    @Mock
    private Counter counter;

    @Mock
    private PlatformTransactionManager transactionManager;

    @InjectMocks
    private OrderService orderService;

    @BeforeEach
    void setUp() {
        // lenient: cancel tests never create orders, so the counter is unused there
        lenient().when(meterRegistry.counter(anyString())).thenReturn(counter);
    }

    @Test
    void shouldCreateOrderSuccessfully() {
        // Arrange
        OrderService.CreateOrderRequest request = new OrderService.CreateOrderRequest(
                "CUST-1", "test@test.com", 
                List.of(new OrderService.CreateOrderRequest.OrderItemRequest(
                        "P1", "Prod 1", 1, new BigDecimal("10.00")))
        );

        Order savedOrder = Order.builder()
                .customerId("CUST-1")
                .totalAmount(new BigDecimal("10.00"))
                .build();
        
        // Use reflection on the 'id' field which is in BaseEntity or Order
        try {
            java.lang.reflect.Field idField = null;
            Class<?> current = savedOrder.getClass();
            while (current != null && idField == null) {
                try {
                    idField = current.getDeclaredField("id");
                } catch (NoSuchFieldException e) {
                    current = current.getSuperclass();
                }
            }
            if (idField != null) {
                idField.setAccessible(true);
                idField.set(savedOrder, "order-123");
            }
        } catch (Exception e) {
            log.error("Failed to set ID via reflection", e);
        }

        when(orderRepository.saveAndFlush(any(Order.class))).thenReturn(savedOrder);

        // Act
        String orderId = orderService.createOrder(request);

        // Assert
        assertThat(orderId).isEqualTo("order-123");
        verify(orderRepository).saveAndFlush(any(Order.class));
        verify(eventPublisher).publishEvent(any(OrderCreatedEvent.class));
        verify(counter).increment();
    }

    private Order orderInStatus(OrderStatus status) {
        Order order = Order.builder().id("order-1").customerId("CUST-1")
                .totalAmount(new BigDecimal("10.00")).status(status).build();
        when(orderRepository.findById("order-1")).thenReturn(Optional.of(order));
        return order;
    }

    @Test
    void cancelReservedOrderReleasesInventory() {
        Order order = orderInStatus(OrderStatus.INVENTORY_RESERVED);

        orderService.cancelOrder("order-1");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
        verify(orderRepository).save(order);
        verify(eventPublisher).publishEvent(any(OrderCancelledEvent.class));
    }

    @Test
    void cancelAlreadyCancelledOrderIsNoOp() {
        orderInStatus(OrderStatus.CANCELLED);

        orderService.cancelOrder("order-1");

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cancelPendingOrderIsRejected() {
        Order order = orderInStatus(OrderStatus.PENDING);

        assertThatThrownBy(() -> orderService.cancelOrder("order-1"))
                .isInstanceOf(OrderStateConflictException.class);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cancelConfirmedOrderIsRejected() {
        orderInStatus(OrderStatus.COMPLETED);

        assertThatThrownBy(() -> orderService.cancelOrder("order-1"))
                .isInstanceOf(OrderStateConflictException.class);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void confirmReservedOrderPublishesCompletedEventWithItems() {
        Order order = orderInStatus(OrderStatus.INVENTORY_RESERVED);
        order.addItem(com.showcase.ordersystem.orders.internal.OrderItem.builder()
                .productId("P1").productName("Prod 1").quantity(2).unitPrice(BigDecimal.ONE).build());

        orderService.confirmOrder("order-1");

        assertThat(order.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        org.mockito.ArgumentCaptor<OrderCompletedEvent> event = org.mockito.ArgumentCaptor.forClass(OrderCompletedEvent.class);
        verify(eventPublisher).publishEvent(event.capture());
        assertThat(event.getValue().items()).containsExactly(new OrderCompletedEvent.OrderItem("P1", 2));
    }

    @Test
    void confirmAlreadyConfirmedOrderIsNoOp() {
        orderInStatus(OrderStatus.COMPLETED);

        orderService.confirmOrder("order-1");

        verify(orderRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void confirmCancelledOrderIsRejected() {
        orderInStatus(OrderStatus.CANCELLED);

        assertThatThrownBy(() -> orderService.confirmOrder("order-1"))
                .isInstanceOf(OrderStateConflictException.class);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void cancelUnknownOrderThrowsNotFound() {
        when(orderRepository.findById("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> orderService.cancelOrder("missing"))
                .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(eventPublisher);
    }

    private static final OrderService.CreateOrderRequest REQUEST = new OrderService.CreateOrderRequest(
            "CUST-1", "test@test.com",
            List.of(new OrderService.CreateOrderRequest.OrderItemRequest("P1", "Prod 1", 1, new BigDecimal("10.00"))));

    @Test
    void concurrentDuplicateKeyReturnsTheWinningOrder() {
        Order winner = Order.builder().id("winner").build();
        // empty on the pre-check (the other request has not committed yet), present on recovery
        when(orderRepository.findByIdempotencyKey("key-1")).thenReturn(Optional.empty(), Optional.of(winner));
        when(orderRepository.saveAndFlush(any(Order.class)))
                .thenThrow(new DataIntegrityViolationException("uk_orders_idempotency_key"));

        assertThat(orderService.createOrder(REQUEST, "key-1")).isEqualTo("winner");
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void integrityViolationWithoutKeyIsRethrown() {
        when(orderRepository.saveAndFlush(any(Order.class)))
                .thenThrow(new DataIntegrityViolationException("boom"));

        assertThatThrownBy(() -> orderService.createOrder(REQUEST, null))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void redeliveredReservationEventNeverRollsAnOrderBack() {
        Order order = orderInStatus(OrderStatus.COMPLETED);

        orderService.onInventoryReserved(new com.showcase.ordersystem.shared.InventoryReservedEvent(
                "order-1", "r1", true, null, java.time.Instant.now()));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.COMPLETED);
        verify(orderRepository, never()).save(any());
    }
}
