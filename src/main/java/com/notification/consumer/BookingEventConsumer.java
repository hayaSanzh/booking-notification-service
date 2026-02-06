package com.notification.consumer;

import com.notification.config.NotificationProperties;
import com.notification.config.RabbitMQConfig;
import com.notification.dto.BookingEvent;
import com.notification.entity.NotificationChannel;
import com.notification.exception.NotificationSendException;
import com.notification.service.NotificationPersistenceService;
import com.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * RabbitMQ consumer for booking events.
 * Handles message processing, retry logic, and DLQ routing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingEventConsumer {

    private final NotificationService notificationService;
    private final NotificationPersistenceService persistenceService;
    private final NotificationProperties properties;
    private final RabbitMQConfig rabbitConfig;
    private final RabbitTemplate rabbitTemplate;

    /**
     * Main listener for booking events from the main queue.
     * Queue name is configured via SpEL from properties.
     */
    @RabbitListener(queues = "#{rabbitMQConfig.queueName}")
    public void handleBookingEvent(BookingEvent event, Message message) {
        log.info("Received booking event: {} type: {}", event.getEventId(), event.getEventType());
        log.debug("Message headers: {}", message.getMessageProperties().getHeaders());

        try {
            // Validate event
            validateEvent(event);

            // Get configured channels
            List<NotificationChannel> channels = getConfiguredChannels();
            
            // Get attempt count using first channel (all channels share same attempt)
            UUID eventUUID = UUID.fromString(event.getEventId());
            int attempt = getAttemptCount(message, eventUUID, channels.get(0));
            log.info("Processing attempt #{} for event {}", attempt, event.getEventId());

            // Process event
            boolean processed = notificationService.processEvent(event, channels);
            
            if (processed) {
                log.info("Event {} processed successfully", event.getEventId());
            } else {
                log.info("Event {} was already processed (idempotent skip)", event.getEventId());
            }

        } catch (NotificationSendException e) {
            // Get attempt for error handling
            List<NotificationChannel> channels = getConfiguredChannels();
            int attempt = getAttemptCount(message, UUID.fromString(event.getEventId()), channels.get(0));
            handleSendException(event, message, attempt, e);
        } catch (Exception e) {
            log.error("Unexpected error processing event {}: {}", event.getEventId(), e.getMessage(), e);
            // Unexpected errors go directly to DLQ
            sendToDeadLetter(event, message, "Unexpected error: " + e.getMessage());
        }
    }

    /**
     * Validate incoming event has required fields.
     */
    private void validateEvent(BookingEvent event) {
        if (event.getEventId() == null) {
            throw new NotificationSendException("Event ID is required", false);
        }
        if (event.getEventType() == null) {
            throw new NotificationSendException("Event type is required", false);
        }
        if (event.getUserEmail() == null || event.getUserEmail().isBlank()) {
            throw new NotificationSendException("User email is required", false);
        }
    }

    /**
     * Get configured notification channels.
     */
    private List<NotificationChannel> getConfiguredChannels() {
        return properties.getChannels().getDefaults().stream()
                .map(s -> NotificationChannel.valueOf(s.toUpperCase()))
                .toList();
    }

    /**
     * Get current attempt count.
     * Uses DB record attempt count as source of truth, falls back to headers.
     */
    @SuppressWarnings("unchecked")
    private int getAttemptCount(Message message, UUID eventId, NotificationChannel channel) {
        // First try to get from database (source of truth)
        UUID channelEventId = persistenceService.createChannelEventId(eventId, channel);
        int dbAttempt = persistenceService.findByEventId(channelEventId)
                .map(n -> n.getAttemptCount() + 1) // +1 because we're about to attempt
                .orElse(1);
        
        if (dbAttempt > 1) {
            log.debug("Got attempt {} from database for event {} channel {}", 
                    dbAttempt, eventId, channel);
            return dbAttempt;
        }
        
        // Fallback to header
        MessageProperties props = message.getMessageProperties();
        Map<String, Object> headers = props.getHeaders();
        
        Object attemptHeader = headers.get(RabbitMQConfig.HEADER_X_ATTEMPT);
        if (attemptHeader instanceof Number) {
            int attempt = ((Number) attemptHeader).intValue();
            log.debug("Got attempt from x-attempt header: {}", attempt);
            return attempt;
        }
        
        // Fallback: count deaths from x-death header
        Object xDeath = headers.get("x-death");
        if (xDeath instanceof List) {
            List<Map<String, Object>> deaths = (List<Map<String, Object>>) xDeath;
            int totalDeaths = 0;
            for (Map<String, Object> death : deaths) {
                Object count = death.get("count");
                if (count instanceof Number) {
                    totalDeaths += ((Number) count).intValue();
                }
            }
            if (totalDeaths > 0) {
                return totalDeaths + 1;
            }
        }
        
        return 1; // First attempt
    }

    /**
     * Handle send exception with retry logic.
     */
    private void handleSendException(BookingEvent event, Message message, int attempt, 
                                      NotificationSendException e) {
        if (!e.isRetryable()) {
            log.warn("Non-retryable error for event {}: {}", event.getEventId(), e.getMessage());
            sendToDeadLetter(event, message, e.getMessage());
            return;
        }

        int maxAttempts = properties.getRetry().getMaxAttempts();
        
        // Update status to FAILED for retry tracking
        markNotificationsAsFailed(event, e.getMessage(), attempt);
        
        if (attempt >= maxAttempts) {
            log.warn("Max attempts ({}) reached for event {}, sending to DLQ", 
                    maxAttempts, event.getEventId());
            sendToDeadLetter(event, message, "Max retry attempts exhausted: " + e.getMessage());
            return;
        }

        // Send to retry queue
        sendToRetryQueue(event, message, attempt);
    }

    /**
     * Mark all channel notifications as FAILED for retry.
     */
    private void markNotificationsAsFailed(BookingEvent event, String error, int attempt) {
        for (String channelStr : properties.getChannels().getDefaults()) {
            NotificationChannel channel = NotificationChannel.valueOf(channelStr.toUpperCase());
            notificationService.markAsFailed(UUID.fromString(event.getEventId()), channel, error, attempt);
        }
    }

    /**
     * Send message to appropriate retry queue based on attempt number.
     * Creates a new message with updated attempt header to preserve through DLX.
     */
    private void sendToRetryQueue(BookingEvent event, Message originalMessage, int attempt) {
        int nextAttempt = attempt + 1;
        List<String> retryQueues = rabbitConfig.getRetryQueueNames();
        int retryIndex = Math.min(attempt - 1, retryQueues.size() - 1);
        String retryQueue = retryQueues.get(retryIndex);
        
        log.info("Sending event {} to retry queue {} (attempt {} -> {})", 
                event.getEventId(), retryQueue, attempt, nextAttempt);

        // Create new message with updated headers (preserves through DLX)
        MessageProperties newProps = new MessageProperties();
        newProps.setContentType(MessageProperties.CONTENT_TYPE_JSON);
        newProps.setHeader(RabbitMQConfig.HEADER_X_ATTEMPT, nextAttempt);
        
        // Copy existing headers if any
        originalMessage.getMessageProperties().getHeaders().forEach((key, value) -> {
            if (!key.equals(RabbitMQConfig.HEADER_X_ATTEMPT)) {
                newProps.setHeader(key, value);
            }
        });
        
        Message newMessage = new Message(originalMessage.getBody(), newProps);
        
        rabbitTemplate.send(rabbitConfig.getRetryExchangeName(), retryQueue, newMessage);
    }

    /**
     * Send message to dead letter queue.
     */
    private void sendToDeadLetter(BookingEvent event, Message message, String reason) {
        log.warn("Sending event {} to DLQ. Reason: {}", event.getEventId(), reason);

        // Mark notifications as DEAD in database
        for (String channelStr : properties.getChannels().getDefaults()) {
            NotificationChannel channel = NotificationChannel.valueOf(channelStr.toUpperCase());
            notificationService.markAsDead(UUID.fromString(event.getEventId()), channel, reason);
        }

        // Add reason to headers
        message.getMessageProperties().setHeader("x-dead-reason", reason);

        rabbitTemplate.send(rabbitConfig.getDlxExchangeName(), rabbitConfig.getDlqRoutingKey(), message);
    }
}
