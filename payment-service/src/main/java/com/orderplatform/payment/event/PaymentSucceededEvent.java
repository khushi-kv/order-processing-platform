package com.orderplatform.payment.event;

import com.orderplatform.payment.entity.Payment;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** "This order is paid." Order Service confirms the order when it reads this. */
public record PaymentSucceededEvent(
        UUID eventId,
        Long orderId,
        String correlationId,
        Instant occurredAt,
        BigDecimal amount,
        String transactionId
) {

    /** The reply to {@code stock}; keeps its correlation id so the whole journey can be followed. */
    public static PaymentSucceededEvent of(StockReservedEvent stock, Payment payment) {
        return new PaymentSucceededEvent(UUID.randomUUID(), payment.getOrderId(), stock.correlationId(),
                Instant.now(), payment.getAmount(), payment.getTransactionId());
    }
}
