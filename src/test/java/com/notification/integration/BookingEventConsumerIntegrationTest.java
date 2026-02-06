package com.notification.integration;

import com.notification.config.RabbitMQConfig;
import com.notification.dto.BookingEvent;
import com.notification.entity.NotificationStatus;
import com.notification.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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

import static org.awaitility.Awaitility.await;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class BookingEventConsumerIntegrationTest {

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
    }

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private NotificationRepository notificationRepository;
    
    @Autowired
    private RabbitMQConfig rabbitConfig;

    @BeforeEach
    void setUp() {
        notificationRepository.deleteAll();
    }

    @Test
    void shouldProcessBookingCreatedEvent() {
        // Given
        UUID eventId = UUID.randomUUID();
        BookingEvent event = BookingEvent.builder()
                .eventId(eventId)
                .eventType(BookingEvent.EventType.BOOKING_CREATED)
                .occurredAt(Instant.now())
                .bookingId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .userEmail("test@example.com")
                .startAt(Instant.now().plusSeconds(3600))
                .endAt(Instant.now().plusSeconds(7200))
                .build();

        // When
        rabbitTemplate.convertAndSend(
                rabbitConfig.getExchangeName(),
                "booking.created",
                event
        );

        // Then
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var notifications = notificationRepository.findAll();
            assertThat(notifications).isNotEmpty();
            assertThat(notifications).anyMatch(n -> 
                    n.getEventType().equals("BOOKING_CREATED") &&
                    n.getStatus() == NotificationStatus.SENT &&
                    n.getRecipient().equals("test@example.com")
            );
        });
    }

    @Test
    void shouldProcessBookingCanceledEvent() {
        // Given
        UUID eventId = UUID.randomUUID();
        BookingEvent event = BookingEvent.builder()
                .eventId(eventId)
                .eventType(BookingEvent.EventType.BOOKING_CANCELED)
                .occurredAt(Instant.now())
                .bookingId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .userEmail("cancel@example.com")
                .startAt(Instant.now().plusSeconds(3600))
                .endAt(Instant.now().plusSeconds(7200))
                .build();

        // When
        rabbitTemplate.convertAndSend(
                rabbitConfig.getExchangeName(),
                "booking.canceled",
                event
        );

        // Then
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var notifications = notificationRepository.findAll();
            assertThat(notifications).isNotEmpty();
            assertThat(notifications).anyMatch(n -> 
                    n.getEventType().equals("BOOKING_CANCELED") &&
                    n.getStatus() == NotificationStatus.SENT
            );
        });
    }

    @Test
    void shouldBeIdempotent_duplicateEventNotProcessedTwice() {
        // Given
        UUID eventId = UUID.randomUUID();
        BookingEvent event = BookingEvent.builder()
                .eventId(eventId)
                .eventType(BookingEvent.EventType.BOOKING_CREATED)
                .occurredAt(Instant.now())
                .bookingId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .userEmail("idempotent@example.com")
                .startAt(Instant.now().plusSeconds(3600))
                .endAt(Instant.now().plusSeconds(7200))
                .build();

        // When - send same event twice
        rabbitTemplate.convertAndSend(
                rabbitConfig.getExchangeName(),
                "booking.created",
                event
        );

        // Wait for first processing
        await().atMost(10, TimeUnit.SECONDS).untilAsserted(() -> {
            var notifications = notificationRepository.findAll();
            assertThat(notifications).isNotEmpty();
        });

        long countAfterFirst = notificationRepository.count();

        // Send duplicate
        rabbitTemplate.convertAndSend(
                rabbitConfig.getExchangeName(),
                "booking.created",
                event
        );

        // Wait a bit for potential duplicate processing
        await().pollDelay(2, TimeUnit.SECONDS).atMost(5, TimeUnit.SECONDS).untilAsserted(() -> {
            // Count should remain the same (idempotent)
            assertThat(notificationRepository.count()).isEqualTo(countAfterFirst);
        });
    }
}
