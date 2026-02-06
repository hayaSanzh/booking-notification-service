package com.notification.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Test notification request")
public class TestNotificationRequest {

    @NotNull(message = "Channel is required")
    @Schema(description = "Notification channel", example = "EMAIL")
    private String channel;

    @NotBlank(message = "Recipient is required")
    @Email(message = "Invalid email format")
    @Schema(description = "Recipient email", example = "user@example.com")
    private String to;

    @NotBlank(message = "Subject is required")
    @Schema(description = "Email subject", example = "Test Notification")
    private String subject;

    @NotBlank(message = "Message is required")
    @Schema(description = "Email message body", example = "Hello, this is a test notification!")
    private String message;
}
