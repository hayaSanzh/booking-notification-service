package com.notification.controller;

import com.notification.dto.NotificationResponse;
import com.notification.dto.PageResponse;
import com.notification.dto.TestNotificationRequest;
import com.notification.entity.Notification;
import com.notification.entity.NotificationChannel;
import com.notification.entity.NotificationStatus;
import com.notification.exception.NotificationNotFoundException;
import com.notification.repository.NotificationRepository;
import com.notification.repository.NotificationSpecification;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
@Tag(name = "Notifications", description = "Notification management endpoints")
public class NotificationController {

    private final NotificationRepository notificationRepository;

    @GetMapping
    @Operation(summary = "Get notifications", description = "Get paginated list of notifications with optional filters")
    public ResponseEntity<PageResponse<NotificationResponse>> getNotifications(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) NotificationStatus status,
            @RequestParam(required = false) NotificationChannel channel,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime dateTo) {

        log.debug("Getting notifications - page: {}, size: {}, status: {}, channel: {}", 
                page, size, status, channel);

        PageRequest pageRequest = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"));
        Page<Notification> notifications = notificationRepository.findAll(
                NotificationSpecification.withFilters(status, channel, dateFrom, dateTo), 
                pageRequest);

        List<NotificationResponse> content = notifications.getContent().stream()
                .map(this::toResponse)
                .toList();

        PageResponse<NotificationResponse> response = PageResponse.<NotificationResponse>builder()
                .content(content)
                .page(notifications.getNumber())
                .size(notifications.getSize())
                .totalElements(notifications.getTotalElements())
                .totalPages(notifications.getTotalPages())
                .last(notifications.isLast())
                .build();

        return ResponseEntity.ok(response);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get notification by ID", description = "Get notification details by ID")
    public ResponseEntity<NotificationResponse> getNotification(@PathVariable UUID id) {
        log.debug("Getting notification by id: {}", id);

        Notification notification = notificationRepository.findById(id)
                .orElseThrow(() -> new NotificationNotFoundException("Notification not found: " + id));

        return ResponseEntity.ok(toResponse(notification));
    }

    @PostMapping("/test")
    @Operation(summary = "Send test notification", description = "Send a test notification for testing purposes")
    public ResponseEntity<Map<String, Object>> sendTestNotification(
            @Valid @RequestBody TestNotificationRequest request) {
        
        log.info("Sending test notification to: {} via {}", request.getTo(), request.getChannel());

        // For now, just log and return success
        // Full implementation will use NotificationService
        return ResponseEntity.ok(Map.of(
                "status", "sent",
                "channel", request.getChannel(),
                "recipient", request.getTo(),
                "subject", request.getSubject(),
                "timestamp", LocalDateTime.now()
        ));
    }

    private NotificationResponse toResponse(Notification notification) {
        return NotificationResponse.builder()
                .id(notification.getId())
                .eventId(notification.getEventId())
                .eventType(notification.getEventType())
                .channel(notification.getChannel())
                .recipient(notification.getRecipient())
                .subject(notification.getSubject())
                .status(notification.getStatus())
                .attemptCount(notification.getAttemptCount())
                .lastError(notification.getLastError())
                .createdAt(notification.getCreatedAt())
                .updatedAt(notification.getUpdatedAt())
                .build();
    }
}
