package com.orderplatform.payment.service;

import com.orderplatform.payment.dto.PaymentResponse;
import com.orderplatform.payment.entity.Payment;
import com.orderplatform.payment.exception.ResourceNotFoundException;
import com.orderplatform.payment.gateway.PaymentGateway;
import com.orderplatform.payment.gateway.PaymentGateway.ChargeResult;
import com.orderplatform.payment.repository.PaymentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Optional;

/** Charges each order once and remembers the result. */
@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentService {

    private final PaymentRepository paymentRepository;
    private final PaymentGateway paymentGateway;

    /**
     * Charges the order, or returns the saved result if it was already charged (Kafka can deliver
     * the same message twice).
     *
     * <p>Not one big transaction on purpose: a real gateway can take seconds, and a database
     * connection shouldn't be held while waiting for it.
     *
     * <p>Known limit: a crash after the charge but before the save would charge again on the next
     * delivery. Harmless with the mock; a real gateway needs the order id as idempotency key (phase 2).
     *
     * @throws IllegalArgumentException if the order id or amount is unusable; nothing is charged
     */
    public Payment pay(Long orderId, BigDecimal amount) {
        // Checked before charging: money must never be taken for a payment we can't save
        if (orderId == null) {
            throw new IllegalArgumentException("Order id is required");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }

        Optional<Payment> alreadyCharged = paymentRepository.findByOrderId(orderId);
        if (alreadyCharged.isPresent()) {
            log.info("Order {} was already charged, returning the saved result", orderId);
            return alreadyCharged.get();
        }

        ChargeResult result = paymentGateway.charge(orderId, amount);
        Payment payment = result.approved()
                ? Payment.succeeded(orderId, amount, result.transactionId())
                : Payment.failed(orderId, amount, result.declineReason());
        return paymentRepository.save(payment);
    }

    /** The payment of one order, for the admin API; 404 if the order was never charged. */
    public PaymentResponse getByOrderId(Long orderId) {
        return paymentRepository.findByOrderId(orderId)
                .map(PaymentResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("No payment found for order " + orderId));
    }
}
