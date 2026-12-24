package com.orderplatform.order.event;

import com.orderplatform.order.entity.Order;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * "This order was placed, please reserve its stock." Product Service reads it.
 *
 * @param eventId       unique per message, so a consumer can spot a repeat
 * @param correlationId ties together all messages of one order's journey
 */
public record OrderCreatedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        List<Item> items
) {

    /** No price: the customer never sends one, Product adds it when it reserves the stock. */
    public record Item(Long productId, int quantity) {
    }

    public static OrderCreatedEvent from(Order order) {
        // The correlation id is generated here for now; Kong will supply it on Day 7
        return new OrderCreatedEvent(UUID.randomUUID(), order.getId(), UUID.randomUUID().toString(), Instant.now(),
                order.getUserId(), order.getItems().stream()
                        .map(item -> new Item(item.getProductId(), item.getQuantity()))
                        .toList());
    }
}
