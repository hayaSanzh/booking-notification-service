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

/**
 * Email notification sender using Spring Mail.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailNotificationSender implements NotificationSender {

    private final JavaMailSender mailSender;
    private final NotificationProperties properties;

    @Override
    public NotificationChannel getChannel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void send(NotificationContent content) {
        log.info("Sending EMAIL to: {}, subject: {}", content.getRecipient(), content.getSubject());

        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(properties.getMail().getFrom());
            message.setTo(content.getRecipient());
            message.setSubject(content.getSubject());
            message.setText(content.getMessage());

            mailSender.send(message);
            
            log.info("EMAIL sent successfully to: {}", content.getRecipient());
        } catch (MailException e) {
            log.error("Failed to send EMAIL to: {}, error: {}", content.getRecipient(), e.getMessage());
            // Mail exceptions are retryable (SMTP timeout, connection issues, etc.)
            throw new NotificationSendException("Failed to send email: " + e.getMessage(), e, true);
        }
    }
}
