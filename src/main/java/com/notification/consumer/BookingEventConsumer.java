package com.notification.consumer;

import com.notification.config.NotificationProperties;
import com.notification.config.RabbitMQConfig;
import com.notification.dto.BookingEvent;
import com.notification.entity.NotificationChannel;
import com.notification.exception.NotificationSendException;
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

/**
 * RabbitMQ consumer for booking events.
 * Handles message processing, retry logic, and DLQ routing.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BookingEventConsumer {

    private final NotificationService notificationService;
    private final NotificationProperties properties;
    private final RabbitTemplate rabbitTemplate;

    /**
     * Main listener for booking events from the main queue.
     */
    @RabbitListener(queues = RabbitMQConfig.QUEUE_NAME)
    public void handleBookingEvent(BookingEvent event, Message message) {
        log.info("Received booking event: {} type: {}", event.getEventId(), event.getEventType());

        int attempt = getAttemptCount(message);
        log.debug("Processing attempt #{} for event {}", attempt, event.getEventId());

        try {
            // Validate event
            validateEvent(event);

            // Get configured channels
            List<NotificationChannel> channels = getConfiguredChannels();

            // Process event
            boolean processed = notificationService.processEvent(event, channels);
            
            if (processed) {
                log.info("Event {} processed successfully", event.getEventId());
            } else {
                log.info("Event {} was already processed (idempotent skip)", event.getEventId());
            }

        } catch (NotificationSendException e) {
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
     * Get current attempt count from message headers.
     */
    private int getAttemptCount(Message message) {
        MessageProperties props = message.getMessageProperties();
        Map<String, Object> headers = props.getHeaders();
        
        Object attemptHeader = headers.get(RabbitMQConfig.HEADER_X_ATTEMPT);
        if (attemptHeader instanceof Number) {
            return ((Number) attemptHeader).intValue();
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
     * Send message to appropriate retry queue based on attempt number.
     */
    private void sendToRetryQueue(BookingEvent event, Message message, int attempt) {
        int nextAttempt = attempt + 1;
        int retryIndex = Math.min(attempt - 1, RabbitMQConfig.RETRY_QUEUE_NAMES.length - 1);
        String retryQueue = RabbitMQConfig.RETRY_QUEUE_NAMES[retryIndex];
        
        log.info("Sending event {} to retry queue {} (attempt {})", 
                event.getEventId(), retryQueue, nextAttempt);

        // Update attempt count in headers
        message.getMessageProperties().setHeader(RabbitMQConfig.HEADER_X_ATTEMPT, nextAttempt);

        rabbitTemplate.send(RabbitMQConfig.RETRY_EXCHANGE_NAME, retryQueue, message);
    }

    /**
     * Send message to dead letter queue.
     */
    private void sendToDeadLetter(BookingEvent event, Message message, String reason) {
        log.warn("Sending event {} to DLQ. Reason: {}", event.getEventId(), reason);

        // Mark notifications as DEAD in database
        for (String channelStr : properties.getChannels().getDefaults()) {
            NotificationChannel channel = NotificationChannel.valueOf(channelStr.toUpperCase());
            notificationService.markAsDead(event.getEventId(), channel, reason);
        }

        // Add reason to headers
        message.getMessageProperties().setHeader("x-dead-reason", reason);

        rabbitTemplate.send(RabbitMQConfig.DLX_EXCHANGE_NAME, "dead", message);
    }
}
