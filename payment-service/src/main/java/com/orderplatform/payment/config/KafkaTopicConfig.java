package com.orderplatform.payment.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/** Topic names Payment uses. It creates the two it sends to; Product creates stock-reserved. */
@Configuration
public class KafkaTopicConfig {

    public static final String STOCK_RESERVED = "stock-reserved";
    public static final String PAYMENT_SUCCESS = "payment-success";
    public static final String PAYMENT_FAILED = "payment-failed";

    /** 3 partitions, so up to 3 copies of the reading service can share the work. One broker, so 1 replica. */
    @Bean
    public NewTopic paymentSuccessTopic() {
        return TopicBuilder.name(PAYMENT_SUCCESS).partitions(3).replicas(1).build();
    }

    @Bean
    public NewTopic paymentFailedTopic() {
        return TopicBuilder.name(PAYMENT_FAILED).partitions(3).replicas(1).build();
    }
}
