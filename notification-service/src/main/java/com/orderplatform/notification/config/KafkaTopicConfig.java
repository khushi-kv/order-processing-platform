package com.orderplatform.notification.config;

/** Topic names Notification reads. Order Service sends to them, so it also creates them. */
public final class KafkaTopicConfig {

    public static final String ORDER_CONFIRMED = "order-confirmed";
    public static final String ORDER_CANCELLED = "order-cancelled";

    private KafkaTopicConfig() {
    }
}
