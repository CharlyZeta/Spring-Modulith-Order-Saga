package com.showcase.ordersystem.orderview.internal;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class OrderViewTest {

    private static final Instant T0 = Instant.parse("2026-11-28T10:00:00Z");

    private OrderView viewWith(OrderView.StatusChange... changes) {
        return new OrderView("o1", "c1", null, null, null, Set.of(changes));
    }

    @Test
    void terminalStatusWinsEvenIfAnEarlierStatusHasALaterTimestamp() {
        // Clock skew between threads: PENDING stamped after CANCELLED must not resurrect the order
        OrderView view = viewWith(
                new OrderView.StatusChange("CANCELLED", T0, "no stock"),
                new OrderView.StatusChange("PENDING", T0.plusMillis(5), null));

        assertThat(view.currentStatus()).isEqualTo("CANCELLED");
    }

    @Test
    void timelineIsSortedByTime() {
        OrderView view = viewWith(
                new OrderView.StatusChange("COMPLETED", T0.plusSeconds(2), null),
                new OrderView.StatusChange("PENDING", T0, null),
                new OrderView.StatusChange("INVENTORY_RESERVED", T0.plusSeconds(1), null));

        assertThat(view.sortedTimeline()).extracting(OrderView.StatusChange::status)
                .containsExactly("PENDING", "INVENTORY_RESERVED", "COMPLETED");
        assertThat(view.currentStatus()).isEqualTo("COMPLETED");
    }

    @Test
    void emptyTimelineIsUnknown() {
        assertThat(new OrderView("o1", null, null, null, null, null).currentStatus()).isEqualTo("UNKNOWN");
    }
}
