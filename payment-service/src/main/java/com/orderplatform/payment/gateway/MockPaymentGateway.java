package com.orderplatform.payment.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A pretend gateway: no real money. Approves any amount up to the limit and declines anything
 * above it, like a card with a spending limit, so both outcomes can be tried from Swagger.
 */
@Component
public class MockPaymentGateway implements PaymentGateway {

    private final BigDecimal declineAbove;

    public MockPaymentGateway(@Value("${app.payment.mock.decline-above:1000}") BigDecimal declineAbove) {
        this.declineAbove = declineAbove;
    }

    @Override
    public ChargeResult charge(Long orderId, BigDecimal amount) {
        if (amount.compareTo(declineAbove) > 0) {
            return ChargeResult.declined("Card declined: amount above " + declineAbove);
        }
        return ChargeResult.approved("mock-" + UUID.randomUUID());
    }
}
