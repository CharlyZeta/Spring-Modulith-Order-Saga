package com.showcase.ordersystem.orderview;

import com.showcase.ordersystem.orderview.internal.OrderView;
import com.showcase.ordersystem.orderview.internal.OrderViewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Query side of CQRS: reads only from the MongoDB projection, never from the write model.
 */
@RestController
@RequestMapping("/api/order-views")
@ConditionalOnProperty(name = "app.read-model.enabled", havingValue = "true", matchIfMissing = true)
@RequiredArgsConstructor
class OrderViewController {

    private final OrderViewRepository repository;

    @GetMapping("/{orderId}")
    ResponseEntity<OrderViewResponse> byId(@PathVariable String orderId) {
        return repository.findById(orderId)
                .map(OrderViewResponse::from)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping
    Page<OrderViewResponse> byCustomer(@RequestParam String customerId,
                                       @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return repository.findByCustomerId(customerId, pageable).map(OrderViewResponse::from);
    }

    record OrderViewResponse(
            String orderId,
            String customerId,
            String status,
            BigDecimal totalAmount,
            List<OrderView.Item> items,
            Instant createdAt,
            List<OrderView.StatusChange> timeline
    ) {
        static OrderViewResponse from(OrderView view) {
            return new OrderViewResponse(view.orderId(), view.customerId(), view.currentStatus(),
                    view.totalAmount(), view.items(), view.createdAt(), view.sortedTimeline());
        }
    }
}
