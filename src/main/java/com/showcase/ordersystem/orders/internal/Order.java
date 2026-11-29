package com.showcase.ordersystem.orders.internal;

import com.showcase.ordersystem.orders.OrderStateConflictException;
import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "orders")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private String id;

    @Column(nullable = false)
    private String customerId;

    @Column(nullable = false)
    private String customerEmail;

    @Column(unique = true)
    private String idempotencyKey;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<OrderItem> items = new ArrayList<>();

    @Column(nullable = false)
    private BigDecimal totalAmount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status;

    @Column(nullable = false)
    private Instant createdAt;

    private Instant completedAt;

    @Version
    private Long version; // Optimistic locking: concurrent cancels must not release stock twice

    public void addItem(OrderItem item) {
        items.add(item);
        item.setOrder(this);
    }

    public void complete() {
        this.status = OrderStatus.COMPLETED;
        this.completedAt = Instant.now();
    }

    public void cancel(String reason) {
        this.status = OrderStatus.CANCELLED;
    }

    /**
     * Manual cancellation requested by the client. Only a reservation that has not been
     * confirmed yet can be cancelled; confirmed stock is already consumed.
     *
     * @return true if reserved stock must be released (compensation), false if already cancelled
     * @throws OrderStateConflictException while the reservation is in progress or after confirmation
     */
    public boolean requestCancellation() {
        return switch (status) {
            case CANCELLED -> false;
            case INVENTORY_RESERVED -> {
                this.status = OrderStatus.CANCELLED;
                yield true;
            }
            case PENDING, COMPLETED -> throw new OrderStateConflictException(id, status.name(), "cancelled");
        };
    }

    /**
     * Confirms a reserved order (e.g. after payment), consuming the reserved stock.
     *
     * @return true if the order was confirmed now, false if it was already confirmed
     * @throws OrderStateConflictException if there is no active reservation to confirm
     */
    public boolean confirm() {
        return switch (status) {
            case COMPLETED -> false;
            case INVENTORY_RESERVED -> {
                complete();
                yield true;
            }
            case PENDING, CANCELLED -> throw new OrderStateConflictException(id, status.name(), "confirmed");
        };
    }

    @PrePersist
    void prePersist() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
        if (status == null) {
            status = OrderStatus.PENDING;
        }
    }
}
