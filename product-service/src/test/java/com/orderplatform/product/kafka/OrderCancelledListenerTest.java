package com.orderplatform.product.kafka;

import com.orderplatform.product.config.KafkaTopicConfig;
import com.orderplatform.product.dto.StockItem;
import com.orderplatform.product.entity.Product;
import com.orderplatform.product.entity.ReservationStatus;
import com.orderplatform.product.repository.ProductRepository;
import com.orderplatform.product.repository.StockReservationRepository;
import com.orderplatform.product.service.StockService;
import com.orderplatform.product.support.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.kafka.core.KafkaTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** An order-cancelled message goes in, the stock comes back; real listener, temporary Kafka and database. */
class OrderCancelledListenerTest extends PostgresTestBase {

    private static final long ORDER = 5001L;
    private static final long NEXT_ORDER = 5002L;

    @Autowired
    private StockService stockService;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private StockReservationRepository reservationRepository;
    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    private Product mouse;

    @BeforeEach
    void setUp() {
        reservationRepository.deleteAll();
        productRepository.deleteAll();
        mouse = productRepository.save(new Product("Mouse", "MS-1", new BigDecimal("499.00"), 6));
    }

    @Test
    void aCancelledOrderGivesItsStockBack() throws InterruptedException {
        hold(ORDER, 3);
        assertThat(stock()).isEqualTo(3);

        sendOrderCancelled(ORDER);

        awaitStock(6);
    }

    @Test
    void theSameCancelTwiceGivesTheStockBackOnce() throws InterruptedException {
        hold(ORDER, 2);
        hold(NEXT_ORDER, 1);

        sendOrderCancelled(ORDER);
        sendOrderCancelled(ORDER);
        // Same key = same partition, read in sequence: once this one is done, both copies were read
        sendOrderCancelled(NEXT_ORDER);
        awaitReleased(NEXT_ORDER);

        assertThat(stock()).isEqualTo(6);
    }

    @Test
    void aCancelReadBeforeTheStockWasHeldWorksWhenItIsSentAgain() throws InterruptedException {
        hold(NEXT_ORDER, 1);
        sendOrderCancelled(ORDER);
        sendOrderCancelled(NEXT_ORDER);
        awaitReleased(NEXT_ORDER); // so the early cancel was read too, and found nothing

        hold(ORDER, 3);
        sendOrderCancelled(ORDER);

        awaitStock(6);
    }

    private void hold(long orderId, int quantity) {
        stockService.reserve(orderId, List.of(new StockItem(mouse.getId(), quantity)));
    }

    /** The same fields Order Service sends. One fixed key, so the messages are read in sequence. */
    private void sendOrderCancelled(long orderId) {
        kafkaTemplate.send(KafkaTopicConfig.ORDER_CANCELLED, "same-key", Map.of(
                "eventId", UUID.randomUUID(), "orderId", orderId, "correlationId", "corr-" + orderId,
                "occurredAt", Instant.now(), "userId", 7, "reason", "Payment failed: Card declined"));
    }

    private int stock() {
        return productRepository.findById(mouse.getId()).orElseThrow().getStock();
    }

    /** The listener works in the background, so check every 200 ms for up to 20 s. */
    private void awaitStock(int expected) throws InterruptedException {
        for (int i = 0; i < 100 && stock() != expected; i++) {
            Thread.sleep(200);
        }
        assertThat(stock()).isEqualTo(expected);
    }

    private void awaitReleased(long orderId) throws InterruptedException {
        for (int i = 0; i < 100 && isHeld(orderId); i++) {
            Thread.sleep(200);
        }
        assertThat(isHeld(orderId)).as("order %d still holds stock", orderId).isFalse();
    }

    private boolean isHeld(long orderId) {
        return !reservationRepository.findByOrderIdAndStatus(orderId, ReservationStatus.RESERVED).isEmpty();
    }
}
