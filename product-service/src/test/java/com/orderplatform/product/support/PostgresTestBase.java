package com.orderplatform.product.support;

import com.orderplatform.product.config.KafkaTopicConfig;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Starts the whole app against a real, throwaway PostgreSQL in Docker (same version as
 * docker-compose). Flyway builds the tables, so tests run on the real schema and constraints.
 *
 * <p>One database for the whole test run: it starts once here and Testcontainers removes it when
 * the run ends. (Letting each test class stop it would break the next class, which reuses the
 * same Spring app and so the same connection.)
 *
 * <p>Kafka is a throwaway one too (in memory), so test messages never reach the local Kafka.
 */
@SpringBootTest(properties = {
        "app.jwt.secret=test-secret-that-is-at-least-32-characters-long",
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}"})
@EmbeddedKafka(topics = {KafkaTopicConfig.ORDER_CREATED, KafkaTopicConfig.ORDER_CANCELLED}, partitions = 3)
public abstract class PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:18-alpine");

    static {
        POSTGRES.start();
    }
}
