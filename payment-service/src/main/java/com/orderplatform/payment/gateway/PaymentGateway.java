package com.orderplatform.payment.gateway;

import java.math.BigDecimal;

/**
 * Whoever really moves the money: a mock today, Stripe test mode in Phase 2. The rest of the
 * service only knows this interface, so swapping the provider changes nothing else.
 */
public interface PaymentGateway {

    /**
     * Charges the order and answers straight away. A real gateway would get the order id as its
     * idempotency key, so a retry after a crash returns the first result instead of charging again.
     */
    ChargeResult charge(Long orderId, BigDecimal amount);

    /** Approved with the provider's transaction id, or declined with a reason. */
    record ChargeResult(boolean approved, String transactionId, String declineReason) {

        public static ChargeResult approved(String transactionId) {
            return new ChargeResult(true, transactionId, null);
        }

        public static ChargeResult declined(String reason) {
            return new ChargeResult(false, null, reason);
        }
    }
}
