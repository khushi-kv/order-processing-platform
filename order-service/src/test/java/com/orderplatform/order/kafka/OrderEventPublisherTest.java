package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
import com.orderplatform.order.dto.OrderItemRequest;
import com.orderplatform.order.dto.PlaceOrderRequest;
import com.orderplatform.order.event.OrderCreatedEvent;
import com.orderplatform.order.service.OrderService;
import com.orderplatform.order.support.PostgresTestBase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** From "place order" to the message in Kafka, with a real PostgreSQL and an in-memory Kafka. */
class OrderEventPublisherTest extends PostgresTestBase {

    private static final Long USER = 7L;

    @Autowired
    private OrderService orderService;
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private TransactionTemplate transactionTemplate;
    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;
    @Autowired
    private EmbeddedKafkaBroker broker;

    @Test
    void aDoubleClickSendsOneMessageWithTheOrderIdAsKey() {
        var request = new PlaceOrderRequest(List.of(new OrderItemRequest(1L, 2), new OrderItemRequest(1L, 1)));
        String key = UUID.randomUUID().toString();
        Long orderId = orderService.place(USER, key, request).id();
        orderService.place(USER, key, request);

        List<ConsumerRecord<String, String>> sent = messagesFor(KafkaTopicConfig.ORDER_CREATED, orderId);

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().value())
                .contains("\"orderId\":" + orderId, "\"userId\":7", "\"items\":[{\"productId\":1,\"quantity\":3}]")
                // The time is readable text, not a number
                .containsPattern("\"occurredAt\":\"\\d{4}-\\d{2}-\\d{2}T");
        assertThat(sent.getFirst().headers().lastHeader("__TypeId__")).as("no Java class name").isNull();
    }

    @Test
    void nothingIsSentWhenTheSaveIsRolledBack() {
        Long rolledBack = 999_999L;
        transactionTemplate.executeWithoutResult(status -> {
            events.publishEvent(event(rolledBack));
            status.setRollbackOnly();
        });

        assertThat(messagesFor(KafkaTopicConfig.ORDER_CREATED, rolledBack)).isEmpty();
    }

    @Test
    @SuppressWarnings("unchecked")
    void kafkaBeingDownDoesNotFailTheOrder() {
        KafkaTemplate<String, Object> down = mock(KafkaTemplate.class);
        when(down.send(any(), any(), any())).thenThrow(new KafkaException("Kafka is down"));

        assertThatCode(() -> new OrderEventPublisher(down).onOrderCreated(event(13L))).doesNotThrowAnyException();
    }

    @Test
    void aCustomerCancelAsksForTheStockBack() {
        Long orderId = placeOrder();
        orderService.cancel(USER, orderId);

        List<ConsumerRecord<String, String>> sent = messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId);

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().value())
                .contains("\"orderId\":" + orderId, "\"reason\":\"Cancelled by customer\"");
    }

    @Test
    void aDeclinedPaymentAsksForTheStockBackOnce() {
        Long orderId = placeOrder();
        reserveStock(orderId);
        orderService.recordPaymentFailed(orderId, "Card declined");
        orderService.recordPaymentFailed(orderId, "Card declined");

        List<ConsumerRecord<String, String>> sent = messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId);

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().value()).contains("\"reason\":\"Payment failed: Card declined\"");
    }

    @Test
    void stockHeldAfterTheCancelIsAskedForAgain() {
        Long orderId = placeOrder();
        orderService.cancel(USER, orderId);
        reserveStock(orderId);

        assertThat(messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId)).hasSize(2);
    }

    @Test
    void anOutOfStockOrderIsAnnouncedAsCancelledOnce() {
        Long orderId = placeOrder();
        orderService.recordStockFailed(orderId, "Insufficient stock");
        orderService.recordStockFailed(orderId, "Insufficient stock");

        List<ConsumerRecord<String, String>> sent = messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId);

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().value()).contains("\"userId\":7", "\"reason\":\"Insufficient stock\"");
    }

    @Test
    void aPaidOrderIsAnnouncedAsConfirmedOnceAndKeepsItsStock() {
        Long orderId = placeOrder();
        reserveStock(orderId);
        orderService.recordPaymentSucceeded(orderId);
        orderService.recordPaymentSucceeded(orderId);
        reserveStock(orderId); // a repeated reply

        List<ConsumerRecord<String, String>> sent = messagesFor(KafkaTopicConfig.ORDER_CONFIRMED, orderId);

        assertThat(sent).hasSize(1);
        assertThat(sent.getFirst().value())
                .contains("\"orderId\":" + orderId, "\"userId\":7", "\"totalAmount\":1497.00");
        assertThat(messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId)).isEmpty();
    }

    @Test
    void aPaymentAfterTheCancelIsNotAnnouncedAsConfirmed() {
        Long orderId = placeOrder();
        reserveStock(orderId);
        orderService.cancel(USER, orderId);
        orderService.recordPaymentSucceeded(orderId);

        assertThat(messagesFor(KafkaTopicConfig.ORDER_CONFIRMED, orderId)).isEmpty();
        assertThat(messagesFor(KafkaTopicConfig.ORDER_CANCELLED, orderId)).hasSize(1);
    }

    private Long placeOrder() {
        var request = new PlaceOrderRequest(List.of(new OrderItemRequest(1L, 3)));
        return orderService.place(USER, UUID.randomUUID().toString(), request).id();
    }

    private void reserveStock(Long orderId) {
        orderService.recordStockReserved(orderId, Map.of(1L, new BigDecimal("499.00")), new BigDecimal("1497.00"));
    }

    /** Reads the whole topic, up to its current end, and keeps the messages of one order. */
    private List<ConsumerRecord<String, String>> messagesFor(String topic, Long orderId) {
        kafkaTemplate.flush();
        List<ConsumerRecord<String, String>> found = new ArrayList<>();
        var settings = KafkaTestUtils.consumerProps(broker, "test", false);
        try (var consumer = new DefaultKafkaConsumerFactory<>(settings,
                new StringDeserializer(), new StringDeserializer()).createConsumer()) {
            List<TopicPartition> partitions = consumer.partitionsFor(topic).stream()
                    .map(info -> new TopicPartition(info.topic(), info.partition()))
                    .toList();
            assertThat(partitions).hasSize(3);
            consumer.assign(partitions);
            consumer.seekToBeginning(partitions);
            var ends = consumer.endOffsets(partitions);
            Instant giveUp = Instant.now().plusSeconds(20);
            while (partitions.stream().anyMatch(p -> consumer.position(p) < ends.get(p))) {
                assertThat(Instant.now()).as("reading the topic took too long").isBefore(giveUp);
                consumer.poll(Duration.ofMillis(200)).forEach(message -> {
                    if (orderId.toString().equals(message.key())) {
                        found.add(message);
                    }
                });
            }
        }
        return found;
    }

    private static OrderCreatedEvent event(Long orderId) {
        return new OrderCreatedEvent(UUID.randomUUID(), orderId, "corr-1", Instant.now(), USER,
                List.of(new OrderCreatedEvent.Item(1L, 3)));
    }
}
