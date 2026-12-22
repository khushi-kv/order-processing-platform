package com.orderplatform.product.kafka;

import com.orderplatform.product.config.KafkaTopicConfig;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import com.orderplatform.product.support.PostgresTestBase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/** An order-created message goes in, a reply comes out; real listener, temporary Kafka and database. */
class OrderCreatedListenerTest extends PostgresTestBase {

    /** Different order ids per test, because the temporary Kafka keeps every message of the run. */
    private static final AtomicLong NEXT_ORDER_ID = new AtomicLong(1000);

    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private StockReservationRepository reservationRepository;
    @Autowired
    private EmbeddedKafkaBroker broker;

    private Product mouse;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAll();
        productRepository.deleteAll();
        mouse = productRepository.save(new Product("Mouse", "MS-1", new BigDecimal("499.00"), 10));
    }

    @Test
    void enoughStockIsHeldAndRepliedWithPricesAndTotal() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        sendOrderCreated(orderId, mouse.getId(), 2);

        String reply = awaitReplies(KafkaTopicConfig.STOCK_RESERVED, orderId, 1).getFirst();

        assertThat(reply).contains("\"orderId\":" + orderId, "\"correlationId\":\"corr-" + orderId + "\"",
                "\"unitPrice\":499.00", "\"totalAmount\":998.00");
        assertThat(stockOf(mouse)).isEqualTo(8);
    }

    @Test
    void notEnoughStockHoldsNothingAndRepliesWithTheReason() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        sendOrderCreated(orderId, mouse.getId(), 11);

        String reply = awaitReplies(KafkaTopicConfig.STOCK_FAILED, orderId, 1).getFirst();

        assertThat(reply).contains("\"orderId\":" + orderId, "Insufficient stock for product " + mouse.getId());
        assertThat(stockOf(mouse)).isEqualTo(10);
        assertThat(reservationRepository.findByOrderId(orderId)).isEmpty();
    }

    @Test
    void aDeletedProductIsRefused() {
        mouse.delete();
        productRepository.save(mouse);
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        sendOrderCreated(orderId, mouse.getId(), 1);

        String reply = awaitReplies(KafkaTopicConfig.STOCK_FAILED, orderId, 1).getFirst();

        assertThat(reply).contains("Product " + mouse.getId() + " is not available");
    }

    @Test
    void theSameMessageTwiceHoldsTheStockOnceAndRepliesTheSameAgain() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        sendOrderCreated(orderId, mouse.getId(), 2);
        sendOrderCreated(orderId, mouse.getId(), 2);

        List<String> replies = awaitReplies(KafkaTopicConfig.STOCK_RESERVED, orderId, 2);

        assertThat(replies).allSatisfy(reply -> assertThat(reply).contains("\"totalAmount\":998.00"));
        assertThat(stockOf(mouse)).isEqualTo(8);
        assertThat(reservationRepository.findByOrderId(orderId)).hasSize(1);
    }

    @Test
    void aBrokenMessageIsSkippedAndTheNextOneStillWorks() {
        send(KafkaTopicConfig.ORDER_CREATED, "broken", "this is not JSON");
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        sendOrderCreated(orderId, mouse.getId(), 1);

        assertThat(awaitReplies(KafkaTopicConfig.STOCK_RESERVED, orderId, 1)).hasSize(1);
    }

    private int stockOf(Product product) {
        return productRepository.findById(product.getId()).orElseThrow().getStock();
    }

    /** Exactly the JSON Order Service sends. */
    private void sendOrderCreated(long orderId, Long productId, int quantity) {
        send(KafkaTopicConfig.ORDER_CREATED, String.valueOf(orderId), """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s","userId":7,
                 "items":[{"productId":%d,"quantity":%d}]}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now(), productId, quantity));
    }

    private void send(String topic, String key, String json) {
        var settings = KafkaTestUtils.producerProps(broker);
        try (var producer = new DefaultKafkaProducerFactory<>(settings, new StringSerializer(), new StringSerializer())
                .createProducer()) {
            producer.send(new ProducerRecord<>(topic, key, json));
        }
    }

    /** Reads the topic from the start until this order has {@code expected} replies, or 20 s pass. */
    private List<String> awaitReplies(String topic, long orderId, int expected) {
        List<String> found = new ArrayList<>();
        var settings = KafkaTestUtils.consumerProps(broker, "test-" + UUID.randomUUID(), false);
        settings.put("auto.offset.reset", "earliest");
        try (var consumer = new DefaultKafkaConsumerFactory<>(settings,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            consumer.subscribe(List.of(topic));
            Instant giveUp = Instant.now().plusSeconds(20);
            while (found.size() < expected && Instant.now().isBefore(giveUp)) {
                for (ConsumerRecord<String, String> message : consumer.poll(Duration.ofMillis(200))) {
                    if (String.valueOf(orderId).equals(message.key())) {
                        found.add(message.value());
                    }
                }
            }
        }
        assertThat(found).as("replies on %s for order %d", topic, orderId).hasSize(expected);
        return found;
    }
}
