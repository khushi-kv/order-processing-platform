package com.orderplatform.product.event;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Product's own copy of Order Service's "order-created" message. Only the JSON is shared, never the
 * Java class, so each service can change its code on its own.
 */
public record OrderCreatedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        List<Item> items
) {

    public record Item(Long productId, int quantity) {
    }
}
