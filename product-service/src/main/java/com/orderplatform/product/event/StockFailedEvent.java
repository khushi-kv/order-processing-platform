package com.orderplatform.product.event;

import java.time.Instant;
import java.util.UUID;

/** "This order can't be served": a product is missing, deleted or short on stock. Nothing was held. */
public record StockFailedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        String reason
) {

    /** The reply to {@code order}; keeps its correlation id so the whole journey can be followed. */
    public static StockFailedEvent of(OrderCreatedEvent order, String reason) {
        return new StockFailedEvent(UUID.randomUUID(), order.orderId(), order.correlationId(), Instant.now(), reason);
    }
}
