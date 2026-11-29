package com.showcase.ordersystem.inventory.internal;

import jakarta.persistence.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@Table(name = "inventory_items")
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class InventoryItem {

    @Id
    private String productId;

    @Column(nullable = false)
    private String productName;

    @Column(nullable = false)
    private int availableQuantity;

    @Column(nullable = false)
    private int reservedQuantity;

    @Version
    private Long version; // Optimistic locking

    private Instant lastUpdated;

    public boolean canReserve(int quantity) {
        return availableQuantity >= quantity;
    }

    public void reserve(int quantity) {
        if (!canReserve(quantity)) {
            throw new IllegalStateException(
                "Insufficient inventory for product: " + productId
            );
        }
        this.availableQuantity -= quantity;
        this.reservedQuantity += quantity;
        this.lastUpdated = Instant.now();
    }

    public void release(int quantity) {
        if (quantity > reservedQuantity) {
            // Releasing more than reserved would create phantom stock; fail the whole compensation instead
            throw new IllegalStateException(String.format(
                "Cannot release %d units of product %s: only %d reserved", quantity, productId, reservedQuantity));
        }
        this.reservedQuantity -= quantity;
        this.availableQuantity += quantity;
        this.lastUpdated = Instant.now();
    }

    /** Reserved units become sold: they leave the reserved bucket and never return to available. */
    public void commitReservation(int quantity) {
        if (quantity > reservedQuantity) {
            throw new IllegalStateException(String.format(
                "Cannot commit %d units of product %s: only %d reserved", quantity, productId, reservedQuantity));
        }
        this.reservedQuantity -= quantity;
        this.lastUpdated = Instant.now();
    }

    @PrePersist
    @PreUpdate
    void updateTimestamp() {
        lastUpdated = Instant.now();
    }
}
