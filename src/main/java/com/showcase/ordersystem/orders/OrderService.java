package com.showcase.ordersystem.orders;

import com.showcase.ordersystem.orders.internal.Order;
import com.showcase.ordersystem.orders.internal.OrderItem;
import com.showcase.ordersystem.orders.internal.OrderRepository;
import com.showcase.ordersystem.orders.internal.OrderStatus;
import com.showcase.ordersystem.shared.InventoryReservedEvent;
import com.showcase.ordersystem.shared.OrderCancelledEvent;
import com.showcase.ordersystem.shared.OrderCompletedEvent;
import com.showcase.ordersystem.shared.OrderCreatedEvent;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityNotFoundException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * Public API of the Orders module.
 * Manages order lifecycle and publishes domain events.
 */
@Service
@Slf4j
public class OrderService {

    private final OrderRepository orderRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate tx;

    public OrderService(OrderRepository orderRepository,
                        ApplicationEventPublisher eventPublisher,
                        MeterRegistry meterRegistry,
                        PlatformTransactionManager transactionManager) {
        this.orderRepository = orderRepository;
        this.eventPublisher = eventPublisher;
        this.meterRegistry = meterRegistry;
        this.tx = new TransactionTemplate(transactionManager);
    }

    public String createOrder(CreateOrderRequest request) {
        return createOrder(request, null);
    }

    /**
     * Not @Transactional on purpose: a duplicate idempotency key from a concurrent request
     * breaks the Hibernate session, so the recovery lookup must run in a fresh transaction.
     */
    public String createOrder(CreateOrderRequest request, String idempotencyKey) {
        try {
            return tx.execute(status -> doCreateOrder(request, idempotencyKey));
        } catch (DataIntegrityViolationException e) {
            if (idempotencyKey == null) {
                throw e;
            }
            log.warn("Concurrent duplicate order for idempotency key: {}", idempotencyKey);
            return orderRepository.findByIdempotencyKey(idempotencyKey)
                    .map(Order::getId)
                    .orElseThrow(() -> e);
        }
    }

    private String doCreateOrder(CreateOrderRequest request, String idempotencyKey) {
        if (idempotencyKey != null) {
            log.info("Checking idempotency key: {}", idempotencyKey);
            var existingOrder = orderRepository.findByIdempotencyKey(idempotencyKey);
            if (existingOrder.isPresent()) {
                log.warn("Duplicate order detected for idempotency key: {}", idempotencyKey);
                return existingOrder.get().getId();
            }
        }

        log.info("Creating order for customer: {}", request.customerId());

        // Build order entity
        Order order = Order.builder()
                .customerId(request.customerId())
                .customerEmail(request.customerEmail())
                .idempotencyKey(idempotencyKey)
                .totalAmount(calculateTotal(request.items()))
                .build();

        // Add items
        request.items().forEach(itemReq -> {
            OrderItem item = OrderItem.builder()
                    .productId(itemReq.productId())
                    .productName(itemReq.productName())
                    .quantity(itemReq.quantity())
                    .unitPrice(itemReq.unitPrice())
                    .build();
            order.addItem(item);
        });

        // Flush now so a duplicate idempotency key fails here, not at commit time
        Order savedOrder = orderRepository.saveAndFlush(order);

        // Publish domain event (Spring Modulith will handle async processing)
        OrderCreatedEvent event = new OrderCreatedEvent(
                savedOrder.getId(),
                savedOrder.getCustomerId(),
                mapToEventItems(savedOrder.getItems()),
                savedOrder.getTotalAmount(),
                Instant.now()
        );
        eventPublisher.publishEvent(event);

        meterRegistry.counter("orders.created.total").increment();
        log.info("Order created with ID: {}", savedOrder.getId());
        return savedOrder.getId();
    }

    /**
     * Listens to inventory reservation events from the Inventory module.
     * This is an example of inter-module communication via events.
     */
    @ApplicationModuleListener
    void onInventoryReserved(InventoryReservedEvent event) {
        log.info("Received inventory reservation event for order: {} (success: {})", 
                event.orderId(), event.success());

        orderRepository.findById(event.orderId()).ifPresent(order -> {
            if (order.getStatus() != OrderStatus.PENDING) {
                // Redelivered event (at-least-once): the order already moved on, never roll it back
                log.info("Order {} is {}, ignoring duplicate InventoryReservedEvent", order.getId(), order.getStatus());
                return;
            }
            if (event.success()) {
                // Rest here until the client confirms (POST /confirm) or cancels
                order.setStatus(OrderStatus.INVENTORY_RESERVED);
                orderRepository.save(order);
                log.info("Order {} has inventory reserved, awaiting confirmation", event.orderId());
            } else {
                log.warn("Inventory reservation failed for order {}: {}", event.orderId(), event.failureReason());
                order.cancel(event.failureReason());
                orderRepository.save(order);
                
                // Do NOT publish cancellation event here because the reservation failed
                // and thus no inventory was ever committed to be released.
            }
        });
    }

    private void publishCancellationEvent(Order order) {
        List<OrderCancelledEvent.OrderItem> items = order.getItems().stream()
                .map(item -> new OrderCancelledEvent.OrderItem(item.getProductId(), item.getQuantity()))
                .toList();

        eventPublisher.publishEvent(new OrderCancelledEvent(
                order.getId(),
                items,
                Instant.now()
        ));
        log.info("OrderCancelledEvent published for order {}", order.getId());
    }

    @Transactional
    public void cancelOrder(String orderId) {
        log.info("Manually cancelling order: {}", orderId);
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new EntityNotFoundException("Order not found: " + orderId));
        if (order.requestCancellation()) {
            orderRepository.save(order);
            publishCancellationEvent(order);
        } else {
            log.info("Order {} already cancelled, nothing to do", orderId);
        }
    }

    @Transactional
    public void confirmOrder(String orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new EntityNotFoundException("Order not found: " + orderId));
        if (!order.confirm()) {
            log.info("Order {} already confirmed, nothing to do", orderId);
            return;
        }
        orderRepository.save(order);
        eventPublisher.publishEvent(new OrderCompletedEvent(
                order.getId(),
                order.getCustomerId(),
                order.getCustomerEmail(),
                order.getItems().stream()
                        .map(item -> new OrderCompletedEvent.OrderItem(item.getProductId(), item.getQuantity()))
                        .toList(),
                Instant.now()
        ));
        log.info("Order {} confirmed", orderId);
    }

    @Transactional(readOnly = true)
    public Optional<OrderInfo> findOrderById(String orderId) {
        return orderRepository.findById(orderId).map(this::mapToOrderInfo);
    }

    @Transactional(readOnly = true)
    public Page<OrderInfo> findAllOrders(Pageable pageable) {
        return orderRepository.findAll(pageable).map(this::mapToOrderInfo);
    }

    @Transactional(readOnly = true)
    public Page<OrderInfo> getOrdersByCustomer(String customerId, Pageable pageable) {
        return orderRepository.findByCustomerId(customerId, pageable)
                .map(this::mapToOrderInfo);
    }

    // Helper methods
    private BigDecimal calculateTotal(List<CreateOrderRequest.OrderItemRequest> items) {
        return items.stream()
                .map(item -> item.unitPrice().multiply(BigDecimal.valueOf(item.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private List<OrderCreatedEvent.OrderItem> mapToEventItems(List<OrderItem> items) {
        return items.stream()
                .map(item -> new OrderCreatedEvent.OrderItem(
                        item.getProductId(),
                        item.getQuantity(),
                        item.getUnitPrice()
                ))
                .collect(Collectors.toList());
    }

    private OrderInfo mapToOrderInfo(Order order) {
        return new OrderInfo(
                order.getId(),
                order.getCustomerId(),
                order.getTotalAmount(),
                order.getStatus().name(),
                order.getCreatedAt()
        );
    }

    // DTOs
    public record CreateOrderRequest(
            @jakarta.validation.constraints.NotBlank(message = "Customer ID is required")
            String customerId,
            
            @jakarta.validation.constraints.Email(message = "Invalid email format")
            @jakarta.validation.constraints.NotBlank(message = "Customer email is required")
            String customerEmail,
            
            @jakarta.validation.constraints.NotEmpty(message = "Order must have at least one item")
            @jakarta.validation.Valid
            List<OrderItemRequest> items
    ) {
        public record OrderItemRequest(
                @jakarta.validation.constraints.NotBlank(message = "Product ID is required")
                String productId,
                
                @jakarta.validation.constraints.NotBlank(message = "Product name is required")
                String productName,
                
                @jakarta.validation.constraints.Min(value = 1, message = "Quantity must be at least 1")
                int quantity,
                
                @jakarta.validation.constraints.NotNull(message = "Unit price is required")
                @jakarta.validation.constraints.DecimalMin(value = "0.0", inclusive = false, message = "Unit price must be greater than 0")
                BigDecimal unitPrice
        ) {}
    }

    public record OrderInfo(
            String orderId,
            String customerId,
            BigDecimal totalAmount,
            String status,
            Instant createdAt
    ) {}
}
