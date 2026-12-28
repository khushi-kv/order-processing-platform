package com.orderplatform.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/** What happens when a Kafka listener fails; Spring Boot uses this for every listener in the service. */
@Configuration
public class KafkaErrorConfig {

    private static final long WAIT_MS = 1000;
    private static final long RETRIES = 9;

    /**
     * Try the message again after 1 second, up to 10 tries in total, then log it and move on.
     * The wait matters when payment-success is read before stock-reserved: it gives the other
     * listener time to finish. A message that isn't valid JSON is skipped at once, without retries.
     */
    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(WAIT_MS, RETRIES));
    }
}
