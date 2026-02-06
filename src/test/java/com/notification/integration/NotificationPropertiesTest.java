package com.notification.integration;

import com.notification.config.NotificationProperties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
@DisplayName("NotificationProperties Configuration")
class NotificationPropertiesTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("notification_test")
            .withUsername("test")
            .withPassword("test");

    @Container
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.12-management-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
    }

    @Autowired
    private NotificationProperties properties;

    @Nested
    @DisplayName("Retry configuration")
    class RetryConfigTests {

        @Test
        @DisplayName("should have default max attempts")
        void shouldHaveDefaultMaxAttempts() {
            assertThat(properties.getRetry().getMaxAttempts()).isEqualTo(5);
        }

        @Test
        @DisplayName("should have default backoff intervals")
        void shouldHaveDefaultBackoffIntervals() {
            assertThat(properties.getRetry().getBackoffIntervals())
                    .containsExactly(1000, 2000, 5000, 10000, 30000);
        }

        @Test
        @DisplayName("backoff intervals should match retry queue count")
        void backoffIntervalsShouldMatchRetryQueueCount() {
            int intervalCount = properties.getRetry().getBackoffIntervals().size();
            assertThat(intervalCount).isEqualTo(5); // 5 retry queues
        }
    }

    @Nested
    @DisplayName("RabbitMQ configuration")
    class RabbitMQConfigTests {

        @Test
        @DisplayName("should have exchange name configured")
        void shouldHaveExchangeName() {
            assertThat(properties.getRabbitmq().getExchange().getName())
                    .isEqualTo("booking.events.x");
        }

        @Test
        @DisplayName("should have DLX configuration")
        void shouldHaveDlxConfiguration() {
            var dlx = properties.getRabbitmq().getDlx();
            assertThat(dlx.getExchangeName()).isEqualTo("booking.events.dlx");
            assertThat(dlx.getQueueName()).isEqualTo("booking.events.dlq");
            assertThat(dlx.getRoutingKey()).isEqualTo("dead");
        }

        @Test
        @DisplayName("should have retry exchange configuration")
        void shouldHaveRetryExchangeConfiguration() {
            var retry = properties.getRabbitmq().getRetry();
            assertThat(retry.getExchangeName()).isEqualTo("booking.events.retry.x");
            assertThat(retry.getReturnRoutingKey()).isEqualTo("booking.retry");
        }
    }

    @Nested
    @DisplayName("Simulation configuration")
    class SimulationConfigTests {

        @Test
        @DisplayName("simulation should be disabled by default")
        void simulationShouldBeDisabledByDefault() {
            assertThat(properties.getSimulation().isFailSmtp()).isFalse();
        }

        @Test
        @DisplayName("fail count should be 0 by default")
        void failCountShouldBeZeroByDefault() {
            assertThat(properties.getSimulation().getFailCount()).isEqualTo(0);
        }
    }
}
