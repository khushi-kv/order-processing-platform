package com.orderplatform.payment.gateway;

import com.orderplatform.payment.gateway.PaymentGateway.ChargeResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class MockPaymentGatewayTest {

    private final MockPaymentGateway gateway = new MockPaymentGateway(new BigDecimal("1000"));

    @ParameterizedTest
    @ValueSource(strings = {"499.00", "1000.00"})
    void approvesUpToTheLimitWithATransactionId(String amount) {
        ChargeResult result = gateway.charge(7L, new BigDecimal(amount));

        assertThat(result.approved()).isTrue();
        assertThat(result.transactionId()).startsWith("mock-");
        assertThat(result.declineReason()).isNull();
    }

    @Test
    void declinesJustAboveTheLimitWithAReason() {
        ChargeResult result = gateway.charge(7L, new BigDecimal("1000.01"));

        assertThat(result.approved()).isFalse();
        assertThat(result.transactionId()).isNull();
        assertThat(result.declineReason()).isEqualTo("Card declined: amount above 1000");
    }
}
