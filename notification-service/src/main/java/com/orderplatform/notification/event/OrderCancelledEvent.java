package com.orderplatform.notification.event;

import java.time.Instant;
import java.util.UUID;

/** "This order was cancelled", and why. Notification's own copy of Order Service's message. */
public record OrderCancelledEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        Long userId,
        String reason
) {
}
