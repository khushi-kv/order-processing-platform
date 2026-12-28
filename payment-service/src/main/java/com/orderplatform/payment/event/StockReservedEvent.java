package com.orderplatform.payment.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * "The stock for this order is held": Payment's signal to charge. Payment's own copy of Product's
 * message, with only the fields it needs; the item list in the JSON is ignored.
 */
public record StockReservedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        BigDecimal totalAmount
) {
}
