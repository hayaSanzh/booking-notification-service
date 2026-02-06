package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("NotificationTemplateService")
class NotificationTemplateServiceTest {

    private NotificationTemplateService templateService;

    @BeforeEach
    void setUp() {
        templateService = new NotificationTemplateService();
    }

    @Nested
    @DisplayName("BOOKING_CREATED events")
    class BookingCreatedTests {

        @Test
        @DisplayName("should generate correct subject for booking created")
        void shouldGenerateCorrectSubject() {
            // Given
            BookingEvent event = createBookingEvent(BookingEvent.EventType.BOOKING_CREATED);

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content.getSubject()).startsWith("Booking Confirmed");
        }

        @Test
        @DisplayName("should include booking details in message")
        void shouldIncludeBookingDetailsInMessage() {
            // Given
            UUID bookingId = UUID.randomUUID();
            UUID resourceId = UUID.randomUUID();
            BookingEvent event = BookingEvent.builder()
                    .eventId(UUID.randomUUID())
                    .eventType(BookingEvent.EventType.BOOKING_CREATED)
                    .bookingId(bookingId)
                    .resourceId(resourceId)
                    .userId(UUID.randomUUID())
                    .userEmail("test@example.com")
                    .startAt(Instant.now().plusSeconds(3600))
                    .endAt(Instant.now().plusSeconds(7200))
                    .build();

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content.getMessage())
                    .contains(bookingId.toString())
                    .contains(resourceId.toString())
                    .contains("Your booking has been confirmed");
        }

        @Test
        @DisplayName("should use user email as recipient")
        void shouldUseUserEmailAsRecipient() {
            // Given
            String email = "customer@booking.com";
            BookingEvent event = createBookingEventWithEmail(
                    BookingEvent.EventType.BOOKING_CREATED, email);

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content.getRecipient()).isEqualTo(email);
        }
    }

    @Nested
    @DisplayName("BOOKING_CANCELED events")
    class BookingCanceledTests {

        @Test
        @DisplayName("should generate correct subject for booking canceled")
        void shouldGenerateCorrectSubject() {
            // Given
            BookingEvent event = createBookingEvent(BookingEvent.EventType.BOOKING_CANCELED);

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content.getSubject()).startsWith("Booking Canceled");
        }

        @Test
        @DisplayName("should include cancellation message")
        void shouldIncludeCancellationMessage() {
            // Given
            BookingEvent event = createBookingEvent(BookingEvent.EventType.BOOKING_CANCELED);

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content.getMessage())
                    .contains("has been canceled")
                    .contains("contact support");
        }
    }

    @Nested
    @DisplayName("Null handling")
    class NullHandlingTests {

        @Test
        @DisplayName("should handle null dates gracefully")
        void shouldHandleNullDatesGracefully() {
            // Given
            BookingEvent event = BookingEvent.builder()
                    .eventId(UUID.randomUUID())
                    .eventType(BookingEvent.EventType.BOOKING_CREATED)
                    .bookingId(UUID.randomUUID())
                    .resourceId(UUID.randomUUID())
                    .userId(UUID.randomUUID())
                    .userEmail("test@example.com")
                    .startAt(null)
                    .endAt(null)
                    .build();

            // When
            NotificationContent content = templateService.generateContent(event);

            // Then
            assertThat(content).isNotNull();
            assertThat(content.getMessage()).contains("N/A");
        }
    }

    private BookingEvent createBookingEvent(BookingEvent.EventType eventType) {
        return createBookingEventWithEmail(eventType, "test@example.com");
    }

    private BookingEvent createBookingEventWithEmail(BookingEvent.EventType eventType, String email) {
        return BookingEvent.builder()
                .eventId(UUID.randomUUID())
                .eventType(eventType)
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
