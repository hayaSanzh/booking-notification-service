package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Service for generating notification content from booking events.
 */
@Slf4j
@Service
public class NotificationTemplateService {

    private static final DateTimeFormatter DATE_TIME_FORMATTER = 
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                    .withZone(ZoneId.systemDefault());

    /**
     * Generate notification content based on event type.
     */
    public NotificationContent generateContent(BookingEvent event) {
        log.debug("Generating notification content for event: {} type: {}", 
                event.getEventId(), event.getEventType());

        return switch (event.getEventType()) {
            case BOOKING_CREATED -> generateBookingCreatedContent(event);
            case BOOKING_CANCELED -> generateBookingCanceledContent(event);
        };
    }

    private NotificationContent generateBookingCreatedContent(BookingEvent event) {
        String subject = "Booking Confirmed - " + formatDateTime(event);
        
        String message = String.format("""
                Dear Customer,
                
                Your booking has been confirmed!
                
                Booking Details:
                - Booking ID: %s
                - Resource ID: %s
                - Start: %s
                - End: %s
                
                Thank you for using our service.
                
                Best regards,
                Booking System
                """,
                event.getBookingId(),
                event.getResourceId(),
                formatInstant(event.getStartAt()),
                formatInstant(event.getEndAt())
        );

        return NotificationContent.builder()
                .recipient(event.getUserEmail())
                .subject(subject)
                .message(message)
                .build();
    }

    private NotificationContent generateBookingCanceledContent(BookingEvent event) {
        String subject = "Booking Canceled - " + formatDateTime(event);
        
        String message = String.format("""
                Dear Customer,
                
                Your booking has been canceled.
                
                Canceled Booking Details:
                - Booking ID: %s
                - Resource ID: %s
                - Original Start: %s
                - Original End: %s
                
                If you did not request this cancellation, please contact support.
                
                Best regards,
                Booking System
                """,
                event.getBookingId(),
                event.getResourceId(),
                formatInstant(event.getStartAt()),
                formatInstant(event.getEndAt())
        );

        return NotificationContent.builder()
                .recipient(event.getUserEmail())
                .subject(subject)
                .message(message)
                .build();
    }

    private String formatDateTime(BookingEvent event) {
        return formatInstant(event.getStartAt());
    }

    private String formatInstant(java.time.Instant instant) {
        if (instant == null) {
            return "N/A";
        }
        return DATE_TIME_FORMATTER.format(instant);
    }
}
