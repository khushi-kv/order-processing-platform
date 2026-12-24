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

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** Product's reply goes in, the order changes; real listener, temporary Kafka and database. */
class StockReplyListenerTest extends PostgresTestBase {

    private static final Long USER = 7L;
    private static final Long MOUSE = 2L;

    @Autowired
    private OrderService orderService;
    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void stockReservedFillsInThePricesAndTotal() {
        Long orderId = placeOrderFor2Mice();

        sendStockReserved(orderId);

        OrderResponse order = awaitOrder(orderId, o -> o.status() == OrderStatus.STOCK_RESERVED);
        assertThat(order.totalAmount()).isEqualByComparingTo("998.00");
        assertThat(order.items().getFirst().unitPrice()).isEqualByComparingTo("499.00");
        assertThat(order.cancelReason()).isNull();
    }

    @Test
    void stockFailedCancelsWithProductsReason() {
        Long orderId = placeOrderFor2Mice();

        sendStockFailed(orderId, "Insufficient stock for product 2");

        OrderResponse order = awaitOrder(orderId, o -> o.status() == OrderStatus.CANCELLED);
        assertThat(order.cancelReason()).isEqualTo("Insufficient stock for product 2");
        assertThat(order.totalAmount()).isNull();
    }

    @Test
    void theSameReplyTwiceChangesTheOrderOnce() {
        Long orderId = placeOrderFor2Mice();

        sendStockReserved(orderId);
        sendStockReserved(orderId);
        awaitOrder(orderId, o -> o.status() == OrderStatus.STOCK_RESERVED);
        // Same key = same partition, read in sequence: once this one is done, both copies were read
        Long next = placeOrderFor2Mice();
        sendStockReserved(next, orderId.toString());
        awaitOrder(next, o -> o.status() == OrderStatus.STOCK_RESERVED);

        assertThat(orderService.get(USER, orderId).totalAmount()).isEqualByComparingTo("998.00");
    }

    @Test
    void aReplyForAnOrderTheCustomerAlreadyCancelledIsIgnored() {
        Long orderId = placeOrderFor2Mice();
        orderService.cancel(USER, orderId);

        sendStockReserved(orderId);
        Long next = placeOrderFor2Mice();
        sendStockReserved(next, orderId.toString());
        awaitOrder(next, o -> o.status() == OrderStatus.STOCK_RESERVED);

        OrderResponse cancelled = orderService.get(USER, orderId);
        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancelReason()).isEqualTo("Cancelled by customer");
        assertThat(cancelled.totalAmount()).isNull();
    }

    @Test
    void aBrokenOrUnknownReplyIsSkippedAndTheNextOneStillWorks() {
        send(KafkaTopicConfig.STOCK_RESERVED, "broken", "this is not JSON");
        sendStockReserved(999_999L);
        Long orderId = placeOrderFor2Mice();

        sendStockReserved(orderId);

        awaitOrder(orderId, o -> o.status() == OrderStatus.STOCK_RESERVED);
    }

    private Long placeOrderFor2Mice() {
        var request = new PlaceOrderRequest(List.of(new OrderItemRequest(MOUSE, 2)));
        return orderService.place(USER, UUID.randomUUID().toString(), request).id();
    }

    private void sendStockReserved(Long orderId) {
        sendStockReserved(orderId, orderId.toString());
    }

    /** Exactly the JSON Product sends for 2 mice at 499.00; the key picks the partition. */
    private void sendStockReserved(Long orderId, String key) {
        send(KafkaTopicConfig.STOCK_RESERVED, key, """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s",
                 "items":[{"productId":%d,"quantity":2,"unitPrice":499.00}],"totalAmount":998.00}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now(), MOUSE));
    }

    private void sendStockFailed(Long orderId, String reason) {
        send(KafkaTopicConfig.STOCK_FAILED, orderId.toString(), """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s","reason":"%s"}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now(), reason));
    }

    private void send(String topic, String key, String json) {
        var settings = KafkaTestUtils.producerProps(broker);
        try (var producer = new DefaultKafkaProducerFactory<>(settings, new StringSerializer(), new StringSerializer())
                .createProducer()) {
            producer.send(new ProducerRecord<>(topic, key, json));
        }
    }

    /** The listener works in the background, so check the order every 200 ms for up to 20 s. */
    private OrderResponse awaitOrder(Long orderId, Predicate<OrderResponse> expected) {
        Instant giveUp = Instant.now().plus(Duration.ofSeconds(20));
        OrderResponse order = orderService.get(USER, orderId);
        while (!expected.test(order) && Instant.now().isBefore(giveUp)) {
            sleep();
            order = orderService.get(USER, orderId);
        }
        assertThat(expected.test(order)).as("order %d reached the expected state, but is %s", orderId, order).isTrue();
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
