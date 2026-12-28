package com.orderplatform.order.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** Payment's "yes": the order is paid. Order's own copy of the message; it matches Payment's JSON, no shared code. */
public record PaymentSucceededEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        BigDecimal amount,
        String transactionId
) {
}
