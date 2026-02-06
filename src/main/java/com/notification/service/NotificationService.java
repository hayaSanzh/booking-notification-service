package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import com.notification.entity.Notification;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import com.notification.exception.NotificationSendException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Core notification processing service.
 * Handles idempotency, and dispatch to channels.
 * Delegates persistence to NotificationPersistenceService for transaction isolation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationPersistenceService persistenceService;
    private final NotificationTemplateService templateService;
    private final List<NotificationSender> senders;

    private Map<NotificationChannel, NotificationSender> senderMap;

    /**
     * Process a booking event and send notifications.
     * Implements idempotency check by eventId.
     * NOTE: Not transactional - uses separate transactions per operation
     * to ensure notification records persist even on retry failures.
     *
     * @param event the booking event
     * @param channels list of channels to send to
     * @return true if processed (new event), false if duplicate
     */
    public boolean processEvent(BookingEvent event, List<NotificationChannel> channels) {
        UUID eventId = UUID.fromString(event.getEventId());
        log.info("Processing event: {} type: {}", eventId, event.getEventType());

        // Generate notification content
        NotificationContent content = templateService.generateContent(event);
        
        // Validate content
        if (content.getRecipient() == null || content.getRecipient().isBlank()) {
            log.error("Event {} has no recipient email, cannot send notification", eventId);
            throw new NotificationSendException("Recipient email is required", false);
        }

        boolean anyProcessed = false;

        // Process each channel
        for (NotificationChannel channel : channels) {
            boolean processed = processChannel(event, content, channel);
            anyProcessed = anyProcessed || processed;
        }

        return anyProcessed;
    }

    /**
     * Process notification for a specific channel.
     * @return true if processed, false if skipped (idempotent)
     */
    private boolean processChannel(BookingEvent event, NotificationContent content, NotificationChannel channel) {
        UUID eventId = UUID.fromString(event.getEventId());
        UUID channelEventId = persistenceService.createChannelEventId(eventId, channel);
        
        log.debug("Processing channel {} for event {}", channel, eventId);

        // Idempotency check: if already SENT for this channel, skip
        if (persistenceService.existsByEventIdAndStatus(channelEventId, NotificationStatus.SENT)) {
            log.warn("Event {} already SENT for channel {}, skipping (idempotency)", eventId, channel);
            return false;
        }

        // Find or create notification record (committed in separate transaction)
        Notification notification = persistenceService.findOrCreate(event, content, channel, channelEventId);

        // Attempt to send
        try {
            sendNotification(notification, content, channel);
            
            // Mark as sent (separate transaction)
            persistenceService.markAsSent(notification.getId());
            
            log.info("Notification {} sent successfully via {}", notification.getId(), channel);
            return true;
            
        } catch (NotificationSendException e) {
            log.error("Failed to send notification {} via {}: {}", 
                    notification.getId(), channel, e.getMessage());
            
            // Mark as failed (separate transaction - persists even if we throw)
            persistenceService.markAsFailed(notification.getId(), e.getMessage());
            
            // Re-throw if retryable for upstream handling
            if (e.isRetryable()) {
                throw e;
            }
            return false;
        }
    }

    /**
     * Send notification via the appropriate sender.
     */
    private void sendNotification(Notification notification, 
                                   NotificationContent content,
                                   NotificationChannel channel) {
        NotificationSender sender = getSender(channel);
        if (sender == null) {
            throw new NotificationSendException("No sender configured for channel: " + channel, false);
        }
        sender.send(content);
    }

    /**
     * Get sender for a channel.
     */
    private NotificationSender getSender(NotificationChannel channel) {
        if (senderMap == null) {
            senderMap = senders.stream()
                    .collect(Collectors.toMap(NotificationSender::getChannel, Function.identity()));
        }
        return senderMap.get(channel);
    }

    /**
     * Mark notification as DEAD (after exhausting retries).
     * Delegates to persistence service.
     */
    public void markAsDead(UUID eventId, NotificationChannel channel, String error) {
        persistenceService.markAsDead(eventId, channel, error);
    }

    /**
     * Mark notification as FAILED for retry (intermediate failure).
     * Delegates to persistence service.
     */
    public void markAsFailed(UUID eventId, NotificationChannel channel, String error, int attemptNumber) {
        persistenceService.markAsFailed(eventId, channel, error, attemptNumber);
    }
}
