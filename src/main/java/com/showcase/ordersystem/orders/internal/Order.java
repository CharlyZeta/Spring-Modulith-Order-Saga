package com.showcase.ordersystem.orders.internal;

import com.showcase.ordersystem.orders.OrderNotCancellableException;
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
     * Manual cancellation requested by the client.
     *
     * @return true if reserved stock must be released (compensation), false if already cancelled
     * @throws OrderNotCancellableException while the inventory reservation is still in progress
     */
    public boolean requestCancellation() {
        return switch (status) {
            case CANCELLED -> false;
            case COMPLETED, INVENTORY_RESERVED -> {
                this.status = OrderStatus.CANCELLED;
                yield true;
            }
            case PENDING -> throw new OrderNotCancellableException(id, status.name());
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
