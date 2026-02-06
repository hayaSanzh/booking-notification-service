package com.notification.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Event message received from Booking System via RabbitMQ.
 * Contract as defined in TZ.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class BookingEvent {

    @JsonProperty("eventId")
    private UUID eventId;

    @JsonProperty("eventType")
    private EventType eventType;

    @JsonProperty("occurredAt")
    private Instant occurredAt;

    @JsonProperty("bookingId")
    private UUID bookingId;

    @JsonProperty("resourceId")
    private UUID resourceId;

    @JsonProperty("userId")
    private UUID userId;

    @JsonProperty("userEmail")
    private String userEmail;

    @JsonProperty("startAt")
    private Instant startAt;

    @JsonProperty("endAt")
    private Instant endAt;

    public enum EventType {
        BOOKING_CREATED,
        BOOKING_CANCELED
    }
}
