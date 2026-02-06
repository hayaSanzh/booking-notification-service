package com.notification.service;

import com.notification.dto.BookingEvent;
import com.notification.dto.NotificationContent;
import com.notification.entity.Notification;
import com.notification.entity.NotificationAttempt;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import com.notification.repository.NotificationAttemptRepository;
import com.notification.repository.NotificationRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

/**
 * Service for notification persistence operations.
 * All methods run in separate transactions to ensure data persistence
 * even when calling code throws exceptions (e.g., for retry logic).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationPersistenceService {

    private final NotificationRepository notificationRepository;
    private final NotificationAttemptRepository attemptRepository;
    private final ObjectMapper objectMapper;

    /**
     * Find existing notification by event ID.
     */
    @Transactional(readOnly = true)
    public Optional<Notification> findByEventId(UUID eventId) {
        return notificationRepository.findByEventId(eventId);
    }

    /**
     * Check if notification exists with given status.
     */
    @Transactional(readOnly = true)
    public boolean existsByEventIdAndStatus(UUID eventId, NotificationStatus status) {
        return notificationRepository.existsByEventIdAndStatus(eventId, status);
    }

    /**
     * Find existing notification or create new one.
     */
    @Transactional
    public Notification findOrCreate(BookingEvent event,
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
     * Update notification to SENT status.
     */
    @Transactional
    public void markAsSent(UUID notificationId) {
        notificationRepository.findById(notificationId).ifPresent(notification -> {
            notification.markAsSent();
            notification.incrementAttemptCount();
            notificationRepository.save(notification);
            recordAttempt(notification, NotificationStatus.SENT, null);
            log.debug("Notification {} marked as SENT", notificationId);
        });
    }

    /**
     * Update notification to FAILED status.
     */
    @Transactional
    public void markAsFailed(UUID notificationId, String error) {
        notificationRepository.findById(notificationId).ifPresent(notification -> {
            notification.markAsFailed(error);
            notification.incrementAttemptCount();
            notificationRepository.save(notification);
            recordAttempt(notification, NotificationStatus.FAILED, error);
            log.debug("Notification {} marked as FAILED: {}", notificationId, error);
        });
    }

    /**
     * Update notification to FAILED with specific attempt number.
     */
    @Transactional
    public void markAsFailed(UUID eventId, NotificationChannel channel, String error, int attemptNumber) {
        UUID channelEventId = createChannelEventId(eventId, channel);
        notificationRepository.findByEventId(channelEventId)
                .ifPresent(notification -> {
                    notification.markAsFailed(error);
                    notification.setAttemptCount(attemptNumber);
                    notificationRepository.save(notification);
                    recordAttempt(notification, NotificationStatus.FAILED, error);
                    log.info("Notification {} marked as FAILED (attempt {}): {}",
                            notification.getId(), attemptNumber, error);
                });
    }

    /**
     * Mark notification as DEAD (after exhausting retries).
     * Note: We don't record a new attempt here - the last FAILED attempt already exists.
     * We only update the notification status to DEAD.
     */
    @Transactional
    public void markAsDead(UUID eventId, NotificationChannel channel, String error) {
        UUID channelEventId = createChannelEventId(eventId, channel);
        notificationRepository.findByEventId(channelEventId)
                .ifPresent(notification -> {
                    notification.markAsDead(error);
                    notificationRepository.save(notification);
                    // Don't record a new attempt - the last FAILED attempt already exists
                    log.warn("Notification {} marked as DEAD: {}", notification.getId(), error);
                });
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
     * Create a unique ID per channel to allow multi-channel notifications.
     */
    public UUID createChannelEventId(UUID eventId, NotificationChannel channel) {
        long msb = eventId.getMostSignificantBits();
        long lsb = eventId.getLeastSignificantBits() ^ (channel.ordinal() + 1L);
        return new UUID(msb, lsb);
    }
}
