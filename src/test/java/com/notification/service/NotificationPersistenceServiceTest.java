package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import com.notification.entity.Notification;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import com.notification.repository.NotificationAttemptRepository;
import com.notification.repository.NotificationRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("NotificationPersistenceService")
class NotificationPersistenceServiceTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private NotificationAttemptRepository attemptRepository;

    private NotificationPersistenceService service;

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        service = new NotificationPersistenceService(
                notificationRepository, attemptRepository, objectMapper);
    }

    @Nested
    @DisplayName("Idempotency - findOrCreate")
    class IdempotencyTests {

        @Test
        @DisplayName("should return existing notification if already exists")
        void shouldReturnExistingNotification() {
            // Given
            UUID eventId = UUID.randomUUID();
            Notification existing = createNotification(eventId, NotificationStatus.PENDING);
            when(notificationRepository.findByEventId(eventId)).thenReturn(Optional.of(existing));

            BookingEvent event = createBookingEvent();
            NotificationContent content = createContent();

            // When
            Notification result = service.findOrCreate(event, content, NotificationChannel.EMAIL, eventId);

            // Then
            assertThat(result).isEqualTo(existing);
            verify(notificationRepository, never()).save(any());
        }

        @Test
        @DisplayName("should create new notification if not exists")
        void shouldCreateNewNotificationIfNotExists() {
            // Given
            UUID eventId = UUID.randomUUID();
            when(notificationRepository.findByEventId(eventId)).thenReturn(Optional.empty());
            when(notificationRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

            BookingEvent event = createBookingEvent();
            NotificationContent content = createContent();

            // When
            Notification result = service.findOrCreate(event, content, NotificationChannel.EMAIL, eventId);

            // Then
            assertThat(result).isNotNull();
            assertThat(result.getStatus()).isEqualTo(NotificationStatus.PENDING);
            assertThat(result.getAttemptCount()).isEqualTo(0);
            verify(notificationRepository).save(any());
        }

        @Test
        @DisplayName("should not process SENT notification again")
        void shouldNotProcessSentNotificationAgain() {
            // Given
            UUID eventId = UUID.randomUUID();
            when(notificationRepository.existsByEventIdAndStatus(eventId, NotificationStatus.SENT))
                    .thenReturn(true);

            // When
            boolean exists = service.existsByEventIdAndStatus(eventId, NotificationStatus.SENT);

            // Then
            assertThat(exists).isTrue();
        }
    }

    @Nested
    @DisplayName("Status transitions")
    class StatusTransitionTests {

        @Test
        @DisplayName("should transition to SENT and record attempt")
        void shouldTransitionToSent() {
            // Given
            UUID notificationId = UUID.randomUUID();
            Notification notification = createNotification(notificationId, NotificationStatus.PENDING);
            when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

            // When
            service.markAsSent(notificationId);

            // Then
            assertThat(notification.getStatus()).isEqualTo(NotificationStatus.SENT);
            verify(attemptRepository).save(any());
        }

        @Test
        @DisplayName("should transition to FAILED with error message")
        void shouldTransitionToFailed() {
            // Given
            UUID notificationId = UUID.randomUUID();
            Notification notification = createNotification(notificationId, NotificationStatus.PENDING);
            when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

            String errorMessage = "SMTP connection failed";

            // When
            service.markAsFailed(notificationId, errorMessage);

            // Then
            assertThat(notification.getStatus()).isEqualTo(NotificationStatus.FAILED);
            assertThat(notification.getLastError()).isEqualTo(errorMessage);
        }

        @Test
        @DisplayName("should increment attempt count on failure")
        void shouldIncrementAttemptCountOnFailure() {
            // Given
            UUID notificationId = UUID.randomUUID();
            Notification notification = createNotification(notificationId, NotificationStatus.PENDING);
            notification.setAttemptCount(2);
            when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));

            // When
            service.markAsFailed(notificationId, "error");

            // Then
            assertThat(notification.getAttemptCount()).isEqualTo(3);
        }
    }

    @Nested
    @DisplayName("Dead letter handling")
    class DeadLetterTests {

        @Test
        @DisplayName("should transition to DEAD status")
        void shouldTransitionToDead() {
            // Given
            UUID eventId = UUID.randomUUID();
            UUID channelEventId = service.createChannelEventId(eventId, NotificationChannel.EMAIL);
            Notification notification = createNotification(channelEventId, NotificationStatus.FAILED);
            when(notificationRepository.findByEventId(channelEventId)).thenReturn(Optional.of(notification));

            // When
            service.markAsDead(eventId, NotificationChannel.EMAIL, "Max retries exceeded");

            // Then
            assertThat(notification.getStatus()).isEqualTo(NotificationStatus.DEAD);
            assertThat(notification.getLastError()).contains("Max retries exceeded");
        }

        @Test
        @DisplayName("should NOT create duplicate attempt when marking as DEAD")
        void shouldNotCreateDuplicateAttemptWhenMarkingAsDead() {
            // Given
            UUID eventId = UUID.randomUUID();
            UUID channelEventId = service.createChannelEventId(eventId, NotificationChannel.EMAIL);
            Notification notification = createNotification(channelEventId, NotificationStatus.FAILED);
            when(notificationRepository.findByEventId(channelEventId)).thenReturn(Optional.of(notification));

            // When
            service.markAsDead(eventId, NotificationChannel.EMAIL, "Max retries exceeded");

            // Then
            // Should NOT call recordAttempt - the FAILED attempt already exists
            verify(attemptRepository, never()).save(any());
        }
    }

    private Notification createNotification(UUID eventId, NotificationStatus status) {
        Notification notification = Notification.builder()
                .eventId(eventId)
                .eventType("BOOKING_CREATED")
                .channel(NotificationChannel.EMAIL)
                .recipient("test@example.com")
                .subject("Test Subject")
                .payload("{}")
                .status(status)
                .attemptCount(0)
                .build();
        notification.setId(UUID.randomUUID());
        return notification;
    }

    private BookingEvent createBookingEvent() {
        return BookingEvent.builder()
                .eventId(UUID.randomUUID())
                .eventType(BookingEvent.EventType.BOOKING_CREATED)
                .bookingId(UUID.randomUUID())
                .resourceId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .userEmail("test@example.com")
                .startAt(Instant.now())
                .endAt(Instant.now().plusSeconds(3600))
                .build();
    }

    private NotificationContent createContent() {
        return NotificationContent.builder()
                .recipient("test@example.com")
                .subject("Test")
                .message("Test message")
                .build();
    }
}
