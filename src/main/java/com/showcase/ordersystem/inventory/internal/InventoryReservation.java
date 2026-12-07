package com.showcase.ordersystem.inventory.internal;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;

/**
 * What inventory did for an order. Events are delivered at-least-once, so every listener
 * checks this row before touching stock: a redelivered event finds it and does nothing.
 */
@Entity
@Table(name = "inventory_reservations")
@Getter
@Setter
@NoArgsConstructor
public class InventoryReservation {

    public enum Status { RESERVED, FAILED, COMMITTED, RELEASED }

    @Id
    private String orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(nullable = false)
    private Instant createdAt;

    @Version
    private Long version;

    public InventoryReservation(String orderId, Status status) {
        this.orderId = orderId;
        this.status = status;
        this.createdAt = Instant.now();
    }
}
