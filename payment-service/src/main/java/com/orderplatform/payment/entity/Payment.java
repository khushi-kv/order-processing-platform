package com.orderplatform.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * The result of charging one order. Created only through {@link #succeeded} or {@link #failed},
 * so a success always has a transaction id and a failure always has a reason. Never changed after.
 */
@Entity
@Table(name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "order_id", nullable = false, unique = true, updatable = false)
    private Long orderId;

    @Column(nullable = false, precision = 12, scale = 2, updatable = false)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20, updatable = false)
    private PaymentStatus status;

    @Column(name = "transaction_id", length = 100, updatable = false)
    private String transactionId;

    @Column(name = "failure_reason", updatable = false)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private Payment(Long orderId, BigDecimal amount, PaymentStatus status, String transactionId, String failureReason) {
        if (orderId == null) {
            throw new IllegalArgumentException("Order id is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        this.orderId = orderId;
        this.amount = amount;
        this.status = status;
        this.transactionId = transactionId;
        this.failureReason = failureReason;
    }

    /** The gateway took the money; its transaction id is kept for refunds later. */
    public static Payment succeeded(Long orderId, BigDecimal amount, String transactionId) {
        if (transactionId == null || transactionId.isBlank()) {
            throw new IllegalArgumentException("A successful payment needs a transaction id");
        }
        return new Payment(orderId, amount, PaymentStatus.SUCCEEDED, transactionId, null);
    }

    /** The gateway declined; the reason is passed on to Order and shown to the customer. */
    public static Payment failed(Long orderId, BigDecimal amount, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A failed payment needs a reason");
        }
        return new Payment(orderId, amount, PaymentStatus.FAILED, null, reason);
    }

    public boolean isSucceeded() {
        return status == PaymentStatus.SUCCEEDED;
    }

    @PrePersist
    void onCreate() {
        createdAt = Instant.now();
    }
}
