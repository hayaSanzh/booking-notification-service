package com.notification.service;

import com.notification.dto.NotificationContent;
import com.notification.entity.NotificationChannel;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Mock notification sender - logs and records as "sent".
 * Used for testing and as a fallback channel.
 */
@Slf4j
@Service
public class MockNotificationSender implements NotificationSender {

    @Override
    public NotificationChannel getChannel() {
        return NotificationChannel.MOCK;
    }

    @Override
    public void send(NotificationContent content) {
        log.info("=== MOCK NOTIFICATION ===");
        log.info("To: {}", content.getRecipient());
        log.info("Subject: {}", content.getSubject());
        log.info("Message:\n{}", content.getMessage());
        log.info("=== END MOCK NOTIFICATION ===");
        
        // Mock sender always succeeds
    }
}
