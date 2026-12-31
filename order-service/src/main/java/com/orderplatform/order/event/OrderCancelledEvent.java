package com.orderplatform.order.event;

import com.orderplatform.order.entity.Order;

import java.time.Instant;
import java.util.UUID;

/**
 * "This order was cancelled." Product Service reads it to give back any stock it holds, Notification
 * Service to tell the customer. It can be sent more than once for the same order, so Product must
 * give the stock back only once.
 *
 * @param reason why it was cancelled, e.g. "Cancelled by customer"
 */
public record OrderCancelledEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        String reason
) {

    public static OrderCancelledEvent from(Order order) {
        // The correlation id is generated here for now, like in OrderCreatedEvent
        return new OrderCancelledEvent(UUID.randomUUID(), order.getId(), UUID.randomUUID().toString(), Instant.now(),
                order.getUserId(), order.getCancelReason());
    }
}
