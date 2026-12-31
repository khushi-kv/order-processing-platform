package com.orderplatform.notification.service;

import com.orderplatform.notification.event.OrderCancelledEvent;
import com.orderplatform.notification.event.OrderConfirmedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The exact words the customer is told. */
@ExtendWith(OutputCaptureExtension.class)
class NotificationServiceTest {

    private final NotificationService notificationService = new NotificationService();

    @Test
    void aConfirmedOrderTellsTheTotal(CapturedOutput output) {
        notificationService.orderConfirmed(new OrderConfirmedEvent(
                UUID.randomUUID(), 14L, "corr-14", Instant.now(), 7L, new BigDecimal("499.00")));

        assertThat(output).contains("To user 7: your order 14 is confirmed. Total 499.00");
    }

    @Test
    void aCancelledOrderTellsTheReason(CapturedOutput output) {
        notificationService.orderCancelled(new OrderCancelledEvent(
                UUID.randomUUID(), 15L, "corr-15", Instant.now(), 7L, "Payment failed: Card declined"));

        assertThat(output).contains("To user 7: your order 15 is cancelled. Payment failed: Card declined");
    }
}
