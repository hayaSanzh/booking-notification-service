package com.notification.controller;

import com.notification.config.NotificationProperties;
import com.notification.service.EmailNotificationSender;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Admin controller for managing simulation/debug settings.
 * Only use in non-production environments.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "Admin", description = "Admin/Debug endpoints for testing")
public class AdminController {

    private final NotificationProperties properties;
    private final EmailNotificationSender emailSender;

    @GetMapping("/simulation")
    @Operation(summary = "Get simulation settings", 
               description = "Get current SMTP failure simulation settings")
    public ResponseEntity<Map<String, Object>> getSimulationSettings() {
        NotificationProperties.Simulation sim = properties.getSimulation();
        
        return ResponseEntity.ok(Map.of(
                "failSmtp", sim.isFailSmtp(),
                "failCount", sim.getFailCount(),
                "description", sim.isFailSmtp() 
                        ? "SMTP failures are ENABLED" 
                        : "Simulation is OFF"
        ));
    }

    @PostMapping("/simulation/enable")
    @Operation(summary = "Enable SMTP failure simulation", 
               description = "Enable simulated SMTP failures for testing retry/DLQ")
    public ResponseEntity<Map<String, Object>> enableSimulation(
            @RequestParam(defaultValue = "0") int failCount) {
        
        log.warn("SIMULATION MODE ENABLED: SMTP will fail {} times", 
                failCount == 0 ? "indefinitely" : failCount);
        
        properties.getSimulation().setFailSmtp(true);
        properties.getSimulation().setFailCount(failCount);
        emailSender.resetSimulationCounter();
        
        return ResponseEntity.ok(Map.of(
                "status", "enabled",
                "failSmtp", true,
                "failCount", failCount,
                "message", failCount == 0 
                        ? "SMTP will fail indefinitely until disabled"
                        : "SMTP will fail " + failCount + " times then succeed"
        ));
    }

    @PostMapping("/simulation/disable")
    @Operation(summary = "Disable SMTP failure simulation", 
               description = "Disable simulated SMTP failures")
    public ResponseEntity<Map<String, Object>> disableSimulation() {
        log.info("SIMULATION MODE DISABLED: SMTP will work normally");
        
        properties.getSimulation().setFailSmtp(false);
        properties.getSimulation().setFailCount(0);
        emailSender.resetSimulationCounter();
        
        return ResponseEntity.ok(Map.of(
                "status", "disabled",
                "failSmtp", false,
                "message", "SMTP failure simulation disabled"
        ));
    }

    @GetMapping("/retry-config")
    @Operation(summary = "Get retry configuration", 
               description = "Get current retry settings (maxAttempts, backoff intervals)")
    public ResponseEntity<Map<String, Object>> getRetryConfig() {
        NotificationProperties.Retry retry = properties.getRetry();
        
        return ResponseEntity.ok(Map.of(
                "maxAttempts", retry.getMaxAttempts(),
                "backoffIntervals", retry.getBackoffIntervals()
        ));
    }

    @PostMapping("/retry-config")
    @Operation(summary = "Update retry configuration", 
               description = "Update maxAttempts for testing")
    public ResponseEntity<Map<String, Object>> updateRetryConfig(
            @RequestParam int maxAttempts) {
        
        if (maxAttempts < 1 || maxAttempts > 10) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "maxAttempts must be between 1 and 10"
            ));
        }
        
        log.info("Updating maxAttempts from {} to {}", 
                properties.getRetry().getMaxAttempts(), maxAttempts);
        
        properties.getRetry().setMaxAttempts(maxAttempts);
        
        return ResponseEntity.ok(Map.of(
                "status", "updated",
                "maxAttempts", maxAttempts
        ));
    }
}
