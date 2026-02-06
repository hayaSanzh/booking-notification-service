package com.notification.integration;

import com.notification.config.NotificationProperties;
import com.notification.config.RabbitMQConfig;
import com.notification.dto.BookingEvent;
import com.notification.entity.NotificationStatus;
import com.notification.repository.NotificationAttemptRepository;
import com.notification.repository.NotificationRepository;
import org.junit.jupiter.api.*;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.RabbitMQContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * Integration tests for Retry and DLQ flow.
 * Uses Testcontainers for RabbitMQ and PostgreSQL.
 */
@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
@DisplayName("Retry and DLQ Integration Tests")
class RetryDlqIntegrationTest {

    @Container
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("notification_test_db")
            .withUsername("notification")
            .withPassword("notification123");

    @Container
    static RabbitMQContainer rabbitmq = new RabbitMQContainer("rabbitmq:3.12-management-alpine");

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbitmq::getHost);
        registry.add("spring.rabbitmq.port", rabbitmq::getAmqpPort);
        registry.add("spring.rabbitmq.username", () -> "guest");
        registry.add("spring.rabbitmq.password", () -> "guest");
        
        // Enable simulation mode for testing retries
        registry.add("notification.simulation.fail-smtp", () -> "true");
        registry.add("notification.simulation.fail-count", () -> "0"); // Always fail
        
        // Set max attempts to 2 for faster tests
        registry.add("notification.retry.max-attempts", () -> "2");
        
        // Use shorter TTLs for faster tests
        registry.add("notification.retry.backoff-intervals", () -> "100,200,300,400,500");
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private NotificationRepository notificationRepository;

    @Autowired
    private NotificationAttemptRepository attemptRepository;

    @Autowired
    private RabbitMQConfig rabbitConfig;

    @Autowired
    private NotificationProperties properties;

    @BeforeEach
    void setUp() {
        attemptRepository.deleteAll();
        notificationRepository.deleteAll();
        
        // Purge DLQ
        rabbitAdmin.purgeQueue(rabbitConfig.getDlqQueueName());
    }

    @Nested
    @DisplayName("Retry Flow")
    class RetryFlowTests {

        @Test
        @DisplayName("should retry failed message according to max attempts")
        void shouldRetryFailedMessage() {
            // Given
            UUID eventId = UUID.randomUUID();
            BookingEvent event = createBookingEvent(eventId, "retry-test@example.com");

            // When
            rabbitTemplate.convertAndSend(
                    rabbitConfig.getExchangeName(),
                    "booking.created",
                    event
            );

            // Then - wait for retries to complete and message to reach DLQ
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                var notification = notificationRepository.findByEventId(eventId);
                assertThat(notification).isPresent();
                assertThat(notification.get().getStatus()).isEqualTo(NotificationStatus.DEAD);
            });

            // Verify attempt count matches max attempts
            var notification = notificationRepository.findByEventId(eventId).orElseThrow();
            assertThat(notification.getAttemptCount()).isGreaterThanOrEqualTo(2);
        }

        @Test
        @DisplayName("should record attempts in database")
        void shouldRecordAttemptsInDatabase() {
            // Given
            UUID eventId = UUID.randomUUID();
            BookingEvent event = createBookingEvent(eventId, "attempts-test@example.com");

            // When
            rabbitTemplate.convertAndSend(
                    rabbitConfig.getExchangeName(),
                    "booking.created",
                    event
            );

            // Then
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                var notification = notificationRepository.findByEventId(eventId);
                assertThat(notification).isPresent();
                assertThat(notification.get().getStatus()).isEqualTo(NotificationStatus.DEAD);
            });

            // Verify attempts were recorded
            var notification = notificationRepository.findByEventId(eventId).orElseThrow();
            var attempts = attemptRepository.findByNotificationIdOrderByAttemptNumberAsc(notification.getId());
            assertThat(attempts).hasSizeGreaterThanOrEqualTo(2);
        }
    }

    @Nested
    @DisplayName("Dead Letter Queue")
    class DlqTests {

        @Test
        @DisplayName("should send exhausted message to DLQ")
        void shouldSendExhaustedMessageToDlq() {
            // Given
            UUID eventId = UUID.randomUUID();
            BookingEvent event = createBookingEvent(eventId, "dlq-test@example.com");

            // When
            rabbitTemplate.convertAndSend(
                    rabbitConfig.getExchangeName(),
                    "booking.created",
                    event
            );

            // Then - wait for message to reach DLQ
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                Integer messageCount = rabbitAdmin.getQueueInfo(rabbitConfig.getDlqQueueName()).getMessageCount();
                assertThat(messageCount).isGreaterThan(0);
            });
        }

        @Test
        @DisplayName("should mark notification as DEAD when max attempts exceeded")
        void shouldMarkNotificationAsDeadWhenMaxAttemptsExceeded() {
            // Given
            UUID eventId = UUID.randomUUID();
            BookingEvent event = createBookingEvent(eventId, "dead-status@example.com");

            // When
            rabbitTemplate.convertAndSend(
                    rabbitConfig.getExchangeName(),
                    "booking.created",
                    event
            );

            // Then
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                var notification = notificationRepository.findByEventId(eventId);
                assertThat(notification).isPresent();
                assertThat(notification.get().getStatus()).isEqualTo(NotificationStatus.DEAD);
                assertThat(notification.get().getLastError()).contains("Simulated SMTP");
            });
        }
    }

    @Nested
    @DisplayName("Message Headers")
    class MessageHeadersTests {

        @Test
        @DisplayName("should include dead reason header in DLQ message")
        void shouldIncludeDeadReasonHeaderInDlqMessage() {
            // Given
            UUID eventId = UUID.randomUUID();
            BookingEvent event = createBookingEvent(eventId, "header-test@example.com");

            // When
            rabbitTemplate.convertAndSend(
                    rabbitConfig.getExchangeName(),
                    "booking.created",
                    event
            );

            // Then - wait for message in DLQ
            await().atMost(30, TimeUnit.SECONDS).untilAsserted(() -> {
                Integer messageCount = rabbitAdmin.getQueueInfo(rabbitConfig.getDlqQueueName()).getMessageCount();
                assertThat(messageCount).isGreaterThan(0);
            });

            // Verify message has headers
            Message dlqMessage = rabbitTemplate.receive(rabbitConfig.getDlqQueueName(), 5000);
            assertThat(dlqMessage).isNotNull();
            MessageProperties props = dlqMessage.getMessageProperties();
            assertThat(props.getHeaders()).containsKey("x-dead-reason");
        }
    }

    private BookingEvent createBookingEvent(UUID eventId, String email) {
        return BookingEvent.builder()
                .eventId(eventId)
                .eventType(BookingEvent.EventType.BOOKING_CREATED)
                .occurredAt(Instant.now())
                .bookingId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .userEmail(email)
                .startAt(Instant.now().plusSeconds(3600))
                .endAt(Instant.now().plusSeconds(7200))
                .build();
    }
}
