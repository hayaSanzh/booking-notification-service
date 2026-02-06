package com.notification.service;

import com.notification.config.NotificationProperties;
import com.notification.dto.NotificationContent;
import com.notification.entity.NotificationChannel;
import com.notification.exception.NotificationSendException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Email notification sender using Spring Mail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationSender implements NotificationSender {

    private final JavaMailSender mailSender;
    private final NotificationProperties properties;
    
    // Counter for simulation mode (tracks failures per recipient)
    private final AtomicInteger simulationFailureCounter = new AtomicInteger(0);

    @Override
    public NotificationChannel getChannel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(NotificationContent content) {
        log.info("Sending EMAIL to: {}, subject: {}", content.getRecipient(), content.getSubject());

        // Check simulation mode
        checkSimulationMode();

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getMail().getFrom());
            message.setTo(content.getRecipient());
            message.setSubject(content.getSubject());
            message.setText(content.getMessage());

            mailSender.send(message);
            
            log.info("EMAIL sent successfully to: {}", content.getRecipient());
            
            // Reset failure counter on success
            simulationFailureCounter.set(0);
            
        } catch (MailException e) {
            log.error("Failed to send EMAIL to: {}, error: {}", content.getRecipient(), e.getMessage());
            // Mail exceptions are retryable (SMTP timeout, connection issues, etc.)
            throw new NotificationSendException("Failed to send email: " + e.getMessage(), e, true);
        }
    }
    
    /**
     * Check if simulation mode is enabled and throw simulated error.
     */
    private void checkSimulationMode() {
        NotificationProperties.Simulation sim = properties.getSimulation();
        
        if (!sim.isFailSmtp()) {
            return;
        }
        
        int failCount = sim.getFailCount();
        int currentFailures = simulationFailureCounter.incrementAndGet();
        
        // If failCount is 0, always fail. Otherwise fail until we reach failCount.
        if (failCount == 0 || currentFailures <= failCount) {
            log.warn("SIMULATION MODE: Simulating SMTP failure (attempt {} of {})", 
                    currentFailures, failCount == 0 ? "infinite" : failCount);
            throw new NotificationSendException(
                    "Simulated SMTP connection failure (test mode)", true);
        } else {
            log.info("SIMULATION MODE: Allowing success after {} failures", currentFailures - 1);
            simulationFailureCounter.set(0);
        }
    }
    
    /**
     * Reset the simulation failure counter (for testing).
     */
    public void resetSimulationCounter() {
        simulationFailureCounter.set(0);
    }
}
