package com.orderplatform.notification.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** "This order is paid and confirmed." Notification's own copy of Order Service's message. */
public record OrderConfirmedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        BigDecimal totalAmount
) {
}
