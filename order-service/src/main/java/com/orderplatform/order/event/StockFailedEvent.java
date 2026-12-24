package com.orderplatform.order.event;

import java.time.Instant;
import java.util.UUID;

/** Product's "no": nothing was held, and why (out of stock, deleted product...). Order's own copy. */
public record StockFailedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        String reason
) {
}
