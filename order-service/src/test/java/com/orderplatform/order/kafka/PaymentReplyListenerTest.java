package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.OrderResponse;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.entity.OrderStatus;
import com.orderplatform.order.service.OrderService;
import com.orderplatform.order.support.PostgresTestBase;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Payment's reply goes in, the order is finished; real listener, temporary Kafka and database. */
class PaymentReplyListenerTest extends PostgresTestBase {

    private static final Long USER = 7L;
    private static final Long MOUSE = 2L;

    @Autowired
    private OrderService orderService;
    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void paymentSuccessConfirmsTheOrder() {
        Long orderId = orderWithReservedStock();

        sendPaymentSuccess(orderId, orderId);

        OrderResponse order = awaitStatus(orderId, OrderStatus.CONFIRMED);
        assertThat(order.totalAmount()).isEqualByComparingTo("499.00");
        assertThat(order.cancelReason()).isNull();
    }

    @Test
    void paymentFailedCancelsWithTheReason() {
        Long orderId = orderWithReservedStock();

        sendPaymentFailed(orderId, "Card declined: amount above 1000");

        OrderResponse order = awaitStatus(orderId, OrderStatus.CANCELLED);
        assertThat(order.cancelReason()).isEqualTo("Payment failed: Card declined: amount above 1000");
    }

    @Test
    void paymentSuccessBeforeStockReservedIsTriedAgainUntilTheOrderIsReady() throws InterruptedException {
        Long orderId = placeOrder();

        sendPaymentSuccess(orderId, orderId);
        Thread.sleep(1500); // long enough for the first try to fail
        assertThat(orderService.get(USER, orderId).status()).isEqualTo(OrderStatus.CREATED);
        reserveStock(orderId);

        awaitStatus(orderId, OrderStatus.CONFIRMED);
    }

    @Test
    void repeatedLateAndBrokenRepliesChangeNothingAndTheNextOneStillWorks() {
        Long paid = orderWithReservedStock();
        Long cancelled = orderWithReservedStock();
        orderService.cancel(USER, cancelled);
        Long next = orderWithReservedStock();

        // All with the same key = same partition, read in sequence: once "next" is done, all were read
        sendPaymentSuccess(paid, next);
        sendPaymentSuccess(paid, next);
        sendPaymentSuccess(cancelled, next);
        send(KafkaTopicConfig.PAYMENT_SUCCESS, next, "this is not JSON");
        sendPaymentSuccess(999_999L, next);
        sendPaymentSuccess(next, next);
        awaitStatus(next, OrderStatus.CONFIRMED);

        assertThat(orderService.get(USER, paid).status()).isEqualTo(OrderStatus.CONFIRMED);
        OrderResponse stillCancelled = orderService.get(USER, cancelled);
        assertThat(stillCancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(stillCancelled.cancelReason()).isEqualTo("Cancelled by customer");
    }

    private Long placeOrder() {
        var request = new PlaceOrderRequest(List.of(new OrderItemRequest(MOUSE, 1)));
        return orderService.place(USER, UUID.randomUUID().toString(), request).id();
    }

    private void reserveStock(Long orderId) {
        orderService.recordStockReserved(orderId, Map.of(MOUSE, new BigDecimal("499.00")), new BigDecimal("499.00"));
    }

    private Long orderWithReservedStock() {
        Long orderId = placeOrder();
        reserveStock(orderId);
        return orderId;
    }

    /** Exactly the JSON Payment sends; the key picks the partition. */
    private void sendPaymentSuccess(Long orderId, Long key) {
        send(KafkaTopicConfig.PAYMENT_SUCCESS, key, """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s",
                 "amount":499.00,"transactionId":"mock-123"}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now()));
    }

    private void sendPaymentFailed(Long orderId, String reason) {
        send(KafkaTopicConfig.PAYMENT_FAILED, orderId, """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s",
                 "amount":1497.00,"reason":"%s"}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now(), reason));
    }

    private void send(String topic, Long key, String json) {
        var settings = KafkaTestUtils.producerProps(broker);
        try (var producer = new DefaultKafkaProducerFactory<>(settings, new StringSerializer(), new StringSerializer())
                .createProducer()) {
            producer.send(new ProducerRecord<>(topic, key.toString(), json));
        }
    }

    /** The listener works in the background, so check the order every 200 ms for up to 20 s. */
    private OrderResponse awaitStatus(Long orderId, OrderStatus expected) {
        Instant giveUp = Instant.now().plus(Duration.ofSeconds(20));
        OrderResponse order = orderService.get(USER, orderId);
        while (order.status() != expected && Instant.now().isBefore(giveUp)) {
            sleep();
            order = orderService.get(USER, orderId);
        }
        assertThat(order.status()).as("status of order %d", orderId).isEqualTo(expected);
        return order;
    }

    private static void sleep() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
