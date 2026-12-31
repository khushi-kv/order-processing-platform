package com.orderplatform.order.event;

import com.orderplatform.order.entity.Order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** "This order is paid and confirmed." Notification Service reads it to tell the customer. */
public record OrderConfirmedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        BigDecimal totalAmount
) {

    public static OrderConfirmedEvent from(Order order) {
        // The correlation id is generated here for now, like in OrderCreatedEvent
        return new OrderConfirmedEvent(UUID.randomUUID(), order.getId(), UUID.randomUUID().toString(), Instant.now(),
                order.getUserId(), order.getTotalAmount());
    }
}
