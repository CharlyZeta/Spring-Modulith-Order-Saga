package com.showcase.ordersystem.inventory.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryItemTest {

    private InventoryItem item(int available, int reserved) {
        return InventoryItem.builder().productId("P1").productName("P")
                .availableQuantity(available).reservedQuantity(reserved).build();
    }

    @Test
    void releaseMovesReservedBackToAvailable() {
        InventoryItem item = item(8, 2);

        item.release(2);

        assertThat(item.getAvailableQuantity()).isEqualTo(10);
        assertThat(item.getReservedQuantity()).isZero();
    }

    @Test
    void commitReservationConsumesReservedStock() {
        InventoryItem item = item(8, 2);

        item.commitReservation(2);

        assertThat(item.getAvailableQuantity()).isEqualTo(8);
        assertThat(item.getReservedQuantity()).isZero();
    }

    @Test
    void commitMoreThanReservedIsRejected() {
        InventoryItem item = item(8, 2);

        assertThatThrownBy(() -> item.commitReservation(3)).isInstanceOf(IllegalStateException.class);
        assertThat(item.getReservedQuantity()).isEqualTo(2);
    }

    @Test
    void releaseMoreThanReservedIsRejectedWithoutChangingStock() {
        InventoryItem item = item(8, 2);

        assertThatThrownBy(() -> item.release(3)).isInstanceOf(IllegalStateException.class);

        assertThat(item.getAvailableQuantity()).isEqualTo(8);
        assertThat(item.getReservedQuantity()).isEqualTo(2);
    }
}
