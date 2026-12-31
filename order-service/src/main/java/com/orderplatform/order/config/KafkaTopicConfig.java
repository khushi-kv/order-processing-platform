package com.orderplatform.order.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Topic names Order uses. It creates the three it sends to; Product creates the two stock replies and
 * Payment the two payment replies.
 */
@Configuration
public class KafkaTopicConfig {

    public static final String ORDER_CREATED = "order-created";
    public static final String ORDER_CONFIRMED = "order-confirmed";
    public static final String ORDER_CANCELLED = "order-cancelled";
    public static final String STOCK_RESERVED = "stock-reserved";
    public static final String STOCK_FAILED = "stock-failed";
    public static final String PAYMENT_SUCCESS = "payment-success";
    public static final String PAYMENT_FAILED = "payment-failed";

    @Bean
    public NewTopic orderCreatedTopic() {
        return topic(ORDER_CREATED);
    }

    @Bean
    public NewTopic orderConfirmedTopic() {
        return topic(ORDER_CONFIRMED);
    }

    @Bean
    public NewTopic orderCancelledTopic() {
        return topic(ORDER_CANCELLED);
    }

    /** 3 partitions: up to 3 copies of a reading service can share the work. One broker, so 1 replica. */
    private static NewTopic topic(String name) {
        return TopicBuilder.name(name).partitions(3).replicas(1).build();
    }
}
