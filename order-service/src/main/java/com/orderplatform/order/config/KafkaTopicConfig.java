package com.orderplatform.order.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Topics this service sends to; created at startup if they don't exist yet. */
@Configuration
public class KafkaTopicConfig {

    public static final String ORDER_CREATED = "order-created";

    /** 3 partitions: up to 3 copies of Product Service can share the work. One broker, so 1 replica. */
    @Bean
    public NewTopic orderCreatedTopic() {
        return TopicBuilder.name(ORDER_CREATED).partitions(3).replicas(1).build();
    }
}
