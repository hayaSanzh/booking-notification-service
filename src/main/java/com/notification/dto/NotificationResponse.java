package com.notification.dto;

import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Notification response")
public class NotificationResponse {

    @Schema(description = "Notification ID")
    private UUID id;

    @Schema(description = "Event ID for idempotency")
    private UUID eventId;

    @Schema(description = "Event type", example = "BOOKING_CREATED")
    private String eventType;

    @Schema(description = "Notification channel")
    private NotificationChannel channel;

    @Schema(description = "Recipient")
    private String recipient;

    @Schema(description = "Subject")
    private String subject;

    @Schema(description = "Notification status")
    private NotificationStatus status;

    @Schema(description = "Number of delivery attempts")
    private Integer attemptCount;

    @Schema(description = "Last error message if failed")
    private String lastError;

    @Schema(description = "Created timestamp")
    private LocalDateTime createdAt;

    @Schema(description = "Updated timestamp")
    private LocalDateTime updatedAt;
}
