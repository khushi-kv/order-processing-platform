package com.orderplatform.notification.kafka;

import com.orderplatform.notification.config.KafkaTopicConfig;
import com.orderplatform.notification.event.OrderCancelledEvent;
import com.orderplatform.notification.event.OrderConfirmedEvent;
import com.orderplatform.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

/** The JSON Order Service sends goes in, the right notification comes out; real listener, temporary Kafka. */
@SpringBootTest(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
@EmbeddedKafka(topics = {KafkaTopicConfig.ORDER_CONFIRMED, KafkaTopicConfig.ORDER_CANCELLED}, partitions = 3)
class OrderResultListenerTest {

    /** The listener works in the background, so wait up to 20 s for it. */
    private static final int WAIT_MS = 20_000;

    private static final UUID EVENT_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-31T09:00:00Z");

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;
    @MockitoBean
    private NotificationService notificationService;

    @Test
    void aConfirmedOrderIsPassedOn() {
        sendConfirmed(14L);

        verify(notificationService, timeout(WAIT_MS)).orderConfirmed(confirmed(14L));
    }

    @Test
    void aCancelledOrderIsPassedOn() {
        kafkaTemplate.send(KafkaTopicConfig.ORDER_CANCELLED, "15", """
                {"eventId":"%s","orderId":15,"correlationId":"corr-15","occurredAt":"%s","userId":7,
                 "reason":"Insufficient stock"}""".formatted(EVENT_ID, NOW));

        verify(notificationService, timeout(WAIT_MS)).orderCancelled(
                new OrderCancelledEvent(EVENT_ID, 15L, "corr-15", NOW, 7L, "Insufficient stock"));
    }

    @Test
    void aBrokenMessageIsSkippedAndTheNextOneStillWorks() {
        // Same key = same partition, so the broken one is read first
        kafkaTemplate.send(KafkaTopicConfig.ORDER_CONFIRMED, "16", "this is not JSON");
        sendConfirmed(16L);

        verify(notificationService, timeout(WAIT_MS)).orderConfirmed(confirmed(16L));
        verifyNoMoreInteractions(notificationService);
    }

    private void sendConfirmed(Long orderId) {
        kafkaTemplate.send(KafkaTopicConfig.ORDER_CONFIRMED, orderId.toString(), """
                {"eventId":"%s","orderId":%d,"correlationId":"corr-%d","occurredAt":"%s","userId":7,
                 "totalAmount":499.00}""".formatted(EVENT_ID, orderId, orderId, NOW));
    }

    private static OrderConfirmedEvent confirmed(Long orderId) {
        return new OrderConfirmedEvent(EVENT_ID, orderId, "corr-" + orderId, NOW, 7L, new BigDecimal("499.00"));
    }
}
