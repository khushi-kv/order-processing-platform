package com.orderplatform.order.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Payment's "no": the charge was declined, and why. Order's own copy. */
public record PaymentFailedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        BigDecimal amount,
        String reason
) {
}
