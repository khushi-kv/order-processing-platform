package com.orderplatform.product.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Topic names Product uses. It creates the two it sends to; Order Service creates the two order topics. */
@Configuration
public class KafkaTopicConfig {

    public static final String ORDER_CREATED = "order-created";
    public static final String ORDER_CANCELLED = "order-cancelled";
    public static final String STOCK_RESERVED = "stock-reserved";
    public static final String STOCK_FAILED = "stock-failed";

    /** 3 partitions, so up to 3 copies of the reading service can share the work. One broker, so 1 replica. */
    @Bean
    public NewTopic stockReservedTopic() {
        return TopicBuilder.name(STOCK_RESERVED).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic stockFailedTopic() {
        return TopicBuilder.name(STOCK_FAILED).partitions(3).replicas(1).build();
    }
}
