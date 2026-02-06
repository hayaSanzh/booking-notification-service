package com.notification.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Event message received from Booking System via RabbitMQ.
 * Must match the format sent by booking-management-system.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BookingEvent {

    @JsonProperty("eventId")
    private String eventId;

    @JsonProperty("eventType")
    private EventType eventType;

    @JsonProperty("bookingId")
    private Long bookingId;

    @JsonProperty("userEmail")
    private String userEmail;

    @JsonProperty("userFullName")
    private String userFullName;

    @JsonProperty("resourceName")
    private String resourceName;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @JsonProperty("startAt")
    private LocalDateTime startAt;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @JsonProperty("endAt")
    private LocalDateTime endAt;

    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss")
    @JsonProperty("timestamp")
    private LocalDateTime timestamp;

    public enum EventType {
        BOOKING_CREATED,
        BOOKING_CANCELED
    }
}
