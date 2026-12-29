package com.orderplatform.product.event;

import java.time.Instant;
import java.util.UUID;

/** "This order was cancelled, give back its stock." Product's own copy of Order Service's message. */
public record OrderCancelledEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        String reason
) {
}
