package com.orderplatform.payment.kafka;

import com.orderplatform.payment.config.KafkaTopicConfig;
import com.orderplatform.payment.entity.Payment;
import com.orderplatform.payment.event.PaymentFailedEvent;
import com.orderplatform.payment.event.PaymentSucceededEvent;
import com.orderplatform.payment.event.StockReservedEvent;
import com.orderplatform.payment.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Reads every order whose stock is held, charges it and replies with payment-success or
 * payment-failed.
 *
 * <p>Kafka moves Payment's bookmark (offset) only after this method returns, and it returns only
 * after Kafka has accepted the reply. If the reply can't be sent, the same message is tried again;
 * {@link PaymentService#pay} finds the saved payment and charges nothing, so the reply is resent.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StockReservedListener {

    /** How long to wait for Kafka to accept a reply before treating it as failed. */
    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final PaymentService paymentService;
    private final KafkaTemplate<String, Object> kafkaTemplate;

    @KafkaListener(topics = KafkaTopicConfig.STOCK_RESERVED)
    public void onStockReserved(StockReservedEvent stock) {
        Payment payment;
        try {
            payment = paymentService.pay(stock.orderId(), stock.totalAmount());
        } catch (IllegalArgumentException unusable) {
            // Trying again can't fix a message without a valid order id or amount, so log and skip it
            log.error("Skipped stock-reserved for order {}: {}", stock.orderId(), unusable.getMessage());
            return;
        }

        if (payment.isSucceeded()) {
            reply(KafkaTopicConfig.PAYMENT_SUCCESS, payment.getOrderId(), PaymentSucceededEvent.of(stock, payment));
            log.info("Payment succeeded for order {} (amount {})", payment.getOrderId(), payment.getAmount());
        } else {
            reply(KafkaTopicConfig.PAYMENT_FAILED, payment.getOrderId(), PaymentFailedEvent.of(stock, payment));
            log.info("Payment failed for order {}: {}", payment.getOrderId(), payment.getFailureReason());
        }
    }

    /** Sends with the order id as key, and waits until Kafka has really accepted it. */
    private void reply(String topic, Long orderId, Object event) {
        try {
            kafkaTemplate.send(topic, orderId.toString(), event).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while replying for order " + orderId, ex);
        } catch (ExecutionException | TimeoutException ex) {
            // Thrown on purpose: the bookmark stays put and this message is tried again
            throw new IllegalStateException("Could not send " + topic + " for order " + orderId, ex);
        }
    }
}
