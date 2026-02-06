package com.notification.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Internal notification content after template processing.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NotificationContent {

    private String recipient;
    private String subject;
    private String message;
}
