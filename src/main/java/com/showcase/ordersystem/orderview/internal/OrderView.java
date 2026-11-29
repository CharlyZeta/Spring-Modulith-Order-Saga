package com.showcase.ordersystem.orderview.internal;

import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Read model of an order. Fields set by OrderCreatedEvent may still be null if a later event
 * was projected first (eventual consistency).
 */
@Document("order_views")
public record OrderView(
        @Id String orderId,
        String customerId,
        BigDecimal totalAmount,
        List<Item> items,
        Instant createdAt,
        Set<StatusChange> timeline
) {
    // Terminal states outrank intermediate ones, whatever order the events were projected in
    private static final Map<String, Integer> RANK = Map.of(
            "PENDING", 0, "INVENTORY_RESERVED", 1, "COMPLETED", 2, "CANCELLED", 2);

    public record Item(String productId, int quantity, BigDecimal unitPrice) {}

    public record StatusChange(String status, Instant at, String reason) {}

    public List<StatusChange> sortedTimeline() {
        return timeline == null ? List.of()
                : timeline.stream().sorted(Comparator.comparing(StatusChange::at)).toList();
    }

    public String currentStatus() {
        return sortedTimeline().stream()
                .max(Comparator.comparing((StatusChange change) -> RANK.getOrDefault(change.status(), -1))
                        .thenComparing(StatusChange::at))
                .map(StatusChange::status)
                .orElse("UNKNOWN");
    }
}
