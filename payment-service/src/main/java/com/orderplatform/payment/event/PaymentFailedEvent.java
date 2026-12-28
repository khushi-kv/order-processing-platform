package com.orderplatform.payment.event;

import com.orderplatform.payment.entity.Payment;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** "The payment was declined", with the reason. Order Service cancels the order when it reads this. */
public record PaymentFailedEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        BigDecimal amount,
        String reason
) {

    /** The reply to {@code stock}; keeps its correlation id so the whole journey can be followed. */
    public static PaymentFailedEvent of(StockReservedEvent stock, Payment payment) {
        return new PaymentFailedEvent(UUID.randomUUID(), payment.getOrderId(), stock.correlationId(),
                Instant.now(), payment.getAmount(), payment.getFailureReason());
    }
}
