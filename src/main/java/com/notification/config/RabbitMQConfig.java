package com.notification.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    // Main exchange and queue
    public static final String EXCHANGE_NAME = "booking.events.x";
    public static final String QUEUE_NAME = "booking.events.q";
    public static final String ROUTING_KEY_CREATED = "booking.created";
    public static final String ROUTING_KEY_CANCELED = "booking.canceled";
    public static final String ROUTING_KEY_PATTERN = "booking.*";

    // DLX and DLQ
    public static final String DLX_EXCHANGE_NAME = "booking.events.dlx";
    public static final String DLQ_QUEUE_NAME = "booking.events.dlq";

    // Retry queues
    public static final String RETRY_EXCHANGE_NAME = "booking.events.retry.x";
    public static final String[] RETRY_QUEUE_NAMES = {
            "booking.events.retry.1.q",
            "booking.events.retry.2.q",
            "booking.events.retry.3.q",
            "booking.events.retry.4.q",
            "booking.events.retry.5.q"
    };
    public static final int[] RETRY_TTL_MS = {1000, 2000, 5000, 10000, 30000};

    // Header for attempt count
    public static final String HEADER_X_ATTEMPT = "x-attempt";

    // === Main Exchange ===
    @Bean
    public TopicExchange bookingEventsExchange() {
        return new TopicExchange(EXCHANGE_NAME, true, false);
    }

    // === Main Queue with DLX ===
    @Bean
    public Queue bookingEventsQueue() {
        return QueueBuilder.durable(QUEUE_NAME)
                .withArgument("x-dead-letter-exchange", DLX_EXCHANGE_NAME)
                .build();
    }

    @Bean
    public Binding bookingEventsBinding() {
        return BindingBuilder
                .bind(bookingEventsQueue())
                .to(bookingEventsExchange())
                .with(ROUTING_KEY_PATTERN);
    }

    // === DLX Exchange ===
    @Bean
    public TopicExchange deadLetterExchange() {
        return new TopicExchange(DLX_EXCHANGE_NAME, true, false);
    }

    // === DLQ Queue ===
    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DLQ_QUEUE_NAME).build();
    }

    @Bean
    public Binding deadLetterBinding() {
        return BindingBuilder
                .bind(deadLetterQueue())
                .to(deadLetterExchange())
                .with("#");
    }

    // === Retry Exchange ===
    @Bean
    public DirectExchange retryExchange() {
        return new DirectExchange(RETRY_EXCHANGE_NAME, true, false);
    }

    // === Retry Queues with TTL ===
    @Bean
    public Queue retryQueue1() {
        return createRetryQueue(0);
    }

    @Bean
    public Queue retryQueue2() {
        return createRetryQueue(1);
    }

    @Bean
    public Queue retryQueue3() {
        return createRetryQueue(2);
    }

    @Bean
    public Queue retryQueue4() {
        return createRetryQueue(3);
    }

    @Bean
    public Queue retryQueue5() {
        return createRetryQueue(4);
    }

    private Queue createRetryQueue(int index) {
        return QueueBuilder.durable(RETRY_QUEUE_NAMES[index])
                .withArgument("x-message-ttl", RETRY_TTL_MS[index])
                .withArgument("x-dead-letter-exchange", EXCHANGE_NAME)
                .withArgument("x-dead-letter-routing-key", "booking.retry")
                .build();
    }

    // === Retry Bindings ===
    @Bean
    public Binding retryBinding1() {
        return BindingBuilder.bind(retryQueue1()).to(retryExchange()).with(RETRY_QUEUE_NAMES[0]);
    }

    @Bean
    public Binding retryBinding2() {
        return BindingBuilder.bind(retryQueue2()).to(retryExchange()).with(RETRY_QUEUE_NAMES[1]);
    }

    @Bean
    public Binding retryBinding3() {
        return BindingBuilder.bind(retryQueue3()).to(retryExchange()).with(RETRY_QUEUE_NAMES[2]);
    }

    @Bean
    public Binding retryBinding4() {
        return BindingBuilder.bind(retryQueue4()).to(retryExchange()).with(RETRY_QUEUE_NAMES[3]);
    }

    @Bean
    public Binding retryBinding5() {
        return BindingBuilder.bind(retryQueue5()).to(retryExchange()).with(RETRY_QUEUE_NAMES[4]);
    }

    // === Additional binding for retry routing key ===
    @Bean
    public Binding retryToMainBinding() {
        return BindingBuilder
                .bind(bookingEventsQueue())
                .to(bookingEventsExchange())
                .with("booking.retry");
    }

    // === Message Converter ===
    @Bean
    public MessageConverter jsonMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(jsonMessageConverter());
        return template;
    }
}
