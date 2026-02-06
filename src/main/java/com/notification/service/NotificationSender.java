package com.notification.service;

import com.notification.dto.NotificationContent;
import com.notification.entity.NotificationChannel;

/**
 * Interface for notification senders (EMAIL, MOCK, TELEGRAM).
 */
public interface NotificationSender {

    /**
     * Get the channel this sender handles.
     */
    NotificationChannel getChannel();

    /**
     * Send notification.
     * @param content notification content
     * @throws com.notification.exception.NotificationSendException if sending fails
     */
    void send(NotificationContent content);
}
