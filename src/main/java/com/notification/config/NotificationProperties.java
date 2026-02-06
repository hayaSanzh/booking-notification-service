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
    private Simulation simulation = new Simulation();
    private Rabbitmq rabbitmq = new Rabbitmq();

    @Data
    public static class Mail {
        private String from = "noreply@notification.local";
    }

    @Data
    public static class Simulation {
        /**
         * When true, EMAIL sending will fail with simulated SMTP error.
         * Use for testing retry/DLQ logic.
         */
        private boolean failSmtp = false;
        
        /**
         * Number of failures before succeeding (0 = always fail when failSmtp=true).
         */
        private int failCount = 0;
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

    @Data
    public static class Rabbitmq {
        private Exchange exchange = new Exchange();
        private Queue queue = new Queue();
        private Dlx dlx = new Dlx();
        private RetryConfig retry = new RetryConfig();
        private RoutingKeys routingKeys = new RoutingKeys();

        @Data
        public static class Exchange {
            private String name = "booking.events.x";
        }

        @Data
        public static class Queue {
            private String name = "booking.events.q";
        }

        @Data
        public static class Dlx {
            private String exchangeName = "booking.events.dlx";
            private String queueName = "booking.events.dlq";
            private String routingKey = "dead";
        }

        @Data
        public static class RetryConfig {
            private String exchangeName = "booking.events.retry.x";
            private String queuePrefix = "booking.events.retry";
            private String returnRoutingKey = "booking.retry";
        }

        @Data
        public static class RoutingKeys {
            private String created = "booking.created";
            private String canceled = "booking.canceled";
            private String pattern = "booking.*";
        }
    }
}
