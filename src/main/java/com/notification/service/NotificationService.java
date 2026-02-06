package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import com.notification.entity.Notification;
import com.notification.entity.NotificationAttempt;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import com.notification.exception.NotificationSendException;
import com.notification.repository.NotificationAttemptRepository;
import com.notification.repository.NotificationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Core notification processing service.
 * Handles idempotency, persistence, and dispatch to channels.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationService {

    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final NotificationTemplateService templateService;
    private final List<NotificationSender> senders;
    private final ObjectMapper objectMapper;

    private Map<NotificationChannel, NotificationSender> senderMap;

    /**
     * Process a booking event and send notifications.
     * Implements idempotency check by eventId.
     *
     * @param event the booking event
     * @param channels list of channels to send to
     * @return true if processed (new event), false if duplicate
     */
    @Transactional
    public boolean processEvent(BookingEvent event, List<NotificationChannel> channels) {
        UUID eventId = event.getEventId();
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
        UUID eventId = event.getEventId();
        UUID channelEventId = createChannelEventId(eventId, channel);
        
        log.debug("Processing channel {} for event {}", channel, eventId);

        // Idempotency check: if already SENT for this channel, skip
        if (notificationRepository.existsByEventIdAndStatus(channelEventId, NotificationStatus.SENT)) {
            log.warn("Event {} already SENT for channel {}, skipping (idempotency)", eventId, channel);
            return false;
        }

        // Find or create notification record
        Notification notification = findOrCreateNotification(event, content, channel, channelEventId);

        // Attempt to send
        try {
            sendNotification(notification, content, channel);
            
            // Mark as sent
            notification.markAsSent();
            notification.incrementAttemptCount();
            notificationRepository.save(notification);
            
            // Record successful attempt
            recordAttempt(notification, NotificationStatus.SENT, null);
            
            log.info("Notification {} sent successfully via {}", notification.getId(), channel);
            return true;
            
        } catch (NotificationSendException e) {
            log.error("Failed to send notification {} via {}: {}", 
                    notification.getId(), channel, e.getMessage());
            
            notification.markAsFailed(e.getMessage());
            notification.incrementAttemptCount();
            notificationRepository.save(notification);
            
            // Record failed attempt
            recordAttempt(notification, NotificationStatus.FAILED, e.getMessage());
            
            // Re-throw if retryable for upstream handling
            if (e.isRetryable()) {
                throw e;
            }
            return false;
        }
    }

    /**
     * Find existing notification or create new one.
     */
    private Notification findOrCreateNotification(BookingEvent event, 
                                                   NotificationContent content,
                                                   NotificationChannel channel,
                                                   UUID channelEventId) {
        return notificationRepository.findByEventId(channelEventId)
                .orElseGet(() -> {
                    log.debug("Creating new notification for event {} channel {}", 
                            event.getEventId(), channel);
                    
                    Notification notification = Notification.builder()
                            .eventId(channelEventId)
                            .eventType(event.getEventType().name())
                            .channel(channel)
                            .recipient(content.getRecipient())
                            .subject(content.getSubject())
                            .payload(serializeEvent(event))
                            .status(NotificationStatus.PENDING)
                            .attemptCount(0)
                            .build();
                    
                    return notificationRepository.save(notification);
                });
    }

    /**
     * Create a unique ID per channel to allow multi-channel notifications.
     * Uses a deterministic modification of the eventId based on channel.
     */
    private UUID createChannelEventId(UUID eventId, NotificationChannel channel) {
        // Simple approach: XOR the eventId with channel ordinal shifted
        long msb = eventId.getMostSignificantBits();
        long lsb = eventId.getLeastSignificantBits() ^ (channel.ordinal() + 1L);
        return new UUID(msb, lsb);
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
     * Record an attempt in the attempts table.
     */
    private void recordAttempt(Notification notification, NotificationStatus status, String error) {
        NotificationAttempt attempt = NotificationAttempt.builder()
                .notification(notification)
                .attemptNumber(notification.getAttemptCount())
                .status(status)
                .error(error)
                .attemptedAt(LocalDateTime.now())
                .build();
        
        attemptRepository.save(attempt);
    }

    /**
     * Serialize event to JSON for storage.
     */
    private String serializeEvent(BookingEvent event) {
        try {
            return objectMapper.writeValueAsString(event);
        } catch (JsonProcessingException e) {
            log.warn("Failed to serialize event: {}", e.getMessage());
            return event.toString();
        }
    }

    /**
     * Mark notification as DEAD (after exhausting retries).
     */
    @Transactional
    public void markAsDead(UUID eventId, NotificationChannel channel, String error) {
        UUID channelEventId = createChannelEventId(eventId, channel);
        notificationRepository.findByEventId(channelEventId)
                .ifPresent(notification -> {
                    notification.markAsDead(error);
                    notificationRepository.save(notification);
                    recordAttempt(notification, NotificationStatus.DEAD, error);
                    log.warn("Notification {} marked as DEAD: {}", notification.getId(), error);
                });
    }
}
