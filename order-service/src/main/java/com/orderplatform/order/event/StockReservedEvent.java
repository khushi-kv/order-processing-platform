package com.orderplatform.order.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Product's "yes": the stock for this order is held, with the prices. Order's own copy of the
 * message; it matches Product's JSON, no shared code.
 */
public record StockReservedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        List<Item> items,
        BigDecimal totalAmount
) {

    /** One line with the price Product froze when it reserved the stock. */
    public record Item(Long productId, int quantity, BigDecimal unitPrice) {
    }
}
