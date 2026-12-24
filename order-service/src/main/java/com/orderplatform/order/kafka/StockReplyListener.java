package com.orderplatform.order.kafka;

import com.orderplatform.order.config.KafkaTopicConfig;
import com.orderplatform.order.event.StockFailedEvent;
import com.orderplatform.order.event.StockReservedEvent;
import com.orderplatform.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Reads Product's two replies and updates the order. The two topics carry different messages, so
 * each listener says which class to read its JSON into.
 *
 * <p>If saving fails (e.g. the customer cancelled the same order at that moment, so @Version
 * refuses the save), the method throws, the bookmark stays put and Kafka delivers the reply again;
 * the next try sees the fresh order.
 */
@Component
@RequiredArgsConstructor
public class StockReplyListener {

    private final OrderService orderService;

    @KafkaListener(topics = KafkaTopicConfig.STOCK_RESERVED,
            properties = "spring.json.value.default.type=com.orderplatform.order.event.StockReservedEvent")
    public void onStockReserved(StockReservedEvent reply) {
        Map<Long, BigDecimal> unitPrices = reply.items().stream()
                .collect(Collectors.toMap(StockReservedEvent.Item::productId, StockReservedEvent.Item::unitPrice));
        orderService.recordStockReserved(reply.orderId(), unitPrices, reply.totalAmount());
    }

    @KafkaListener(topics = KafkaTopicConfig.STOCK_FAILED,
            properties = "spring.json.value.default.type=com.orderplatform.order.event.StockFailedEvent")
    public void onStockFailed(StockFailedEvent reply) {
        orderService.recordStockFailed(reply.orderId(), reply.reason());
    }
}
