package com.orderplatform.product.event;

import com.orderplatform.product.dto.ReservationResult;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** "The stock for this order is held aside." Carries the prices, so Order Service can show a total. */
public record StockReservedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        List<Item> items,
        BigDecimal totalAmount
) {

    /** One line with the price frozen at reservation time. */
    public record Item(Long productId, int quantity, BigDecimal unitPrice) {
    }

    /** The reply to {@code order}; keeps its correlation id so the whole journey can be followed. */
    public static StockReservedEvent of(OrderCreatedEvent order, ReservationResult result) {
        List<Item> items = result.lines().stream()
                .map(line -> new Item(line.productId(), line.quantity(), line.unitPrice()))
                .toList();
        return new StockReservedEvent(UUID.randomUUID(), order.orderId(), order.correlationId(), Instant.now(),
                items, result.total());
    }
}
