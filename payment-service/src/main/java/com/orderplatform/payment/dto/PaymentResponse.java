package com.orderplatform.payment.dto;

import com.orderplatform.payment.entity.Payment;
import com.orderplatform.payment.entity.PaymentStatus;

import java.math.BigDecimal;
import java.time.Instant;

/** What the API shows for a payment: transactionId only when it succeeded, failureReason only when it failed. */
public record PaymentResponse(
        Long id,
        Long orderId,
        BigDecimal amount,
        PaymentStatus status,
        String transactionId,
        String failureReason,
        Instant createdAt
) {

    public static PaymentResponse from(Payment payment) {
        return new PaymentResponse(payment.getId(), payment.getOrderId(), payment.getAmount(), payment.getStatus(),
                payment.getTransactionId(), payment.getFailureReason(), payment.getCreatedAt());
    }
}
