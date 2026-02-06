package com.notification.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Data
@Configuration
@ConfigurationProperties(prefix = "notification")
public class NotificationProperties {

    private Mail mail = new Mail();
    private Channels channels = new Channels();
    private Retry retry = new Retry();

    @Data
    public static class Mail {
        private String from = "noreply@notification.local";
    }

    @Data
    public static class Channels {
        private List<String> defaults = List.of("EMAIL", "MOCK");
    }

    @Data
    public static class Retry {
        private int maxAttempts = 5;
        private List<Integer> backoffIntervals = List.of(1000, 2000, 5000, 10000, 30000);
    }
}
