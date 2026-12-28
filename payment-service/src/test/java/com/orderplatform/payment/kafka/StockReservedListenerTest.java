package com.orderplatform.payment.kafka;

import com.orderplatform.payment.config.KafkaTopicConfig;
import com.orderplatform.payment.entity.Payment;
import com.orderplatform.payment.gateway.PaymentGateway;
import com.orderplatform.payment.repository.PaymentRepository;
import com.orderplatform.payment.support.PostgresTestBase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/** A stock-reserved message goes in, a payment reply comes out; real listener, temporary Kafka and database. */
class StockReservedListenerTest extends PostgresTestBase {

    /** Different order ids per test, because the temporary Kafka keeps every message of the run. */
    private static final AtomicLong NEXT_ORDER_ID = new AtomicLong(1000);

    @Autowired
    private PaymentRepository paymentRepository;
    @Autowired
    private EmbeddedKafkaBroker broker;
    /** The real mock gateway, watched so we can count the charges. */
    @MockitoSpyBean
    private PaymentGateway gateway;

    @Test
    void anApprovedPaymentIsSavedAndRepliedWithItsTransactionId() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        send(orderId, stockReserved(orderId, "499.00"));

        String reply = awaitReplies(KafkaTopicConfig.PAYMENT_SUCCESS, orderId, 1).getFirst();

        Payment saved = paymentRepository.findByOrderId(orderId).orElseThrow();
        assertThat(saved.isSucceeded()).isTrue();
        assertThat(reply).contains("\"orderId\":" + orderId, "\"correlationId\":\"corr-" + orderId + "\"",
                "\"amount\":499.00", "\"transactionId\":\"" + saved.getTransactionId() + "\"");
    }

    @Test
    void aDeclinedPaymentIsSavedAndRepliedWithTheReason() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        send(orderId, stockReserved(orderId, "1497.00"));

        String reply = awaitReplies(KafkaTopicConfig.PAYMENT_FAILED, orderId, 1).getFirst();

        assertThat(reply).contains("\"orderId\":" + orderId, "\"reason\":\"Card declined: amount above 1000\"");
        assertThat(paymentRepository.findByOrderId(orderId).orElseThrow().isSucceeded()).isFalse();
    }

    @Test
    void theSameMessageTwiceChargesOnceAndRepliesTheSameAgain() {
        long orderId = NEXT_ORDER_ID.incrementAndGet();
        send(orderId, stockReserved(orderId, "499.00"));
        send(orderId, stockReserved(orderId, "499.00"));

        List<String> replies = awaitReplies(KafkaTopicConfig.PAYMENT_SUCCESS, orderId, 2);

        String transactionId = paymentRepository.findByOrderId(orderId).orElseThrow().getTransactionId();
        assertThat(replies).allSatisfy(reply -> assertThat(reply).contains(transactionId));
        verify(gateway, times(1)).charge(eq(orderId), any());
    }

    @Test
    void unusableMessagesChargeNothingAndTheNextOneStillWorks() {
        long badId = NEXT_ORDER_ID.incrementAndGet();
        long goodId = NEXT_ORDER_ID.incrementAndGet();
        // All with the same key, so they share a partition and the good one really waits behind the bad ones
        send(goodId, "this is not JSON");
        send(goodId, stockReserved(badId, "0"));
        send(goodId, stockReserved(goodId, "499.00"));

        assertThat(awaitReplies(KafkaTopicConfig.PAYMENT_SUCCESS, goodId, 1)).hasSize(1);
        verify(gateway, never()).charge(eq(badId), any());
        assertThat(paymentRepository.findByOrderId(badId)).isEmpty();
    }

    /** Exactly the JSON Product Service sends, item list included. */
    private static String stockReserved(long orderId, String total) {
        return """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s",
                 "items":[{"productId":3,"quantity":1,"unitPrice":%s}],"totalAmount":%s}"""
                .formatted(UUID.randomUUID(), orderId, orderId, Instant.now(), total, total);
    }

    private void send(long key, String json) {
        var settings = KafkaTestUtils.producerProps(broker);
        try (var producer = new DefaultKafkaProducerFactory<>(settings, new StringSerializer(), new StringSerializer())
                .createProducer()) {
            producer.send(new ProducerRecord<>(KafkaTopicConfig.STOCK_RESERVED, String.valueOf(key), json));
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
