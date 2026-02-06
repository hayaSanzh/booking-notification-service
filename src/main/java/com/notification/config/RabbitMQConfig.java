package com.notification.config;

import lombok.RequiredArgsConstructor;
import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * RabbitMQ configuration for booking events.
 * All queue/exchange names are configurable via NotificationProperties.
 */
@Configuration
@RequiredArgsConstructor
public class RabbitMQConfig {

    private final NotificationProperties properties;

    // Header for attempt count
    public static final String HEADER_X_ATTEMPT = "x-attempt";

    // === Convenience accessors for queue/exchange names ===
    
    public String getExchangeName() {
        return properties.getRabbitmq().getExchange().getName();
    }

    public String getQueueName() {
        return properties.getRabbitmq().getQueue().getName();
    }

    public String getDlxExchangeName() {
        return properties.getRabbitmq().getDlx().getExchangeName();
    }

    public String getDlqQueueName() {
        return properties.getRabbitmq().getDlx().getQueueName();
    }

    public String getDlqRoutingKey() {
        return properties.getRabbitmq().getDlx().getRoutingKey();
    }

    public String getRetryExchangeName() {
        return properties.getRabbitmq().getRetry().getExchangeName();
    }

    public String getRetryReturnRoutingKey() {
        return properties.getRabbitmq().getRetry().getReturnRoutingKey();
    }

    /**
     * Generate retry queue name for given index (1-based).
     */
    public String getRetryQueueName(int index) {
        return properties.getRabbitmq().getRetry().getQueuePrefix() + "." + index + ".q";
    }

    /**
     * Get all retry queue names based on configured backoff intervals.
     */
    public List<String> getRetryQueueNames() {
        List<Integer> intervals = properties.getRetry().getBackoffIntervals();
        List<String> names = new ArrayList<>();
        for (int i = 1; i <= intervals.size(); i++) {
            names.add(getRetryQueueName(i));
        }
        return names;
    }

    /**
     * Get TTL for retry queue by index (0-based).
     */
    public int getRetryTtl(int index) {
        List<Integer> intervals = properties.getRetry().getBackoffIntervals();
        if (index < intervals.size()) {
            return intervals.get(index);
        }
        return intervals.get(intervals.size() - 1); // Last interval as fallback
    }

    // === Main Exchange ===
    @Bean
    public TopicExchange bookingEventsExchange() {
        return new TopicExchange(getExchangeName(), true, false);
    }

    // === Main Queue with DLX ===
    @Bean
    public Queue bookingEventsQueue() {
        return QueueBuilder.durable(getQueueName())
                .withArgument("x-dead-letter-exchange", getDlxExchangeName())
                .build();
    }

    @Bean
    public Binding bookingEventsBinding() {
        return BindingBuilder
                .bind(bookingEventsQueue())
                .to(bookingEventsExchange())
                .with(properties.getRabbitmq().getRoutingKeys().getPattern());
    }

    // === DLX Exchange ===
    @Bean
    public TopicExchange deadLetterExchange() {
        return new TopicExchange(getDlxExchangeName(), true, false);
    }

    // === DLQ Queue ===
    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(getDlqQueueName()).build();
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
        return new DirectExchange(getRetryExchangeName(), true, false);
    }

    // === Dynamic Retry Queues ===
    @Bean
    public List<Queue> retryQueues() {
        List<Integer> intervals = properties.getRetry().getBackoffIntervals();
        List<Queue> queues = new ArrayList<>();
        
        for (int i = 0; i < intervals.size(); i++) {
            String queueName = getRetryQueueName(i + 1);
            int ttl = intervals.get(i);
            
            Queue queue = QueueBuilder.durable(queueName)
                    .withArgument("x-message-ttl", ttl)
                    .withArgument("x-dead-letter-exchange", getExchangeName())
                    .withArgument("x-dead-letter-routing-key", getRetryReturnRoutingKey())
                    .build();
            queues.add(queue);
        }
        
        return queues;
    }

    // === Dynamic Retry Bindings ===
    @Bean
    public List<Binding> retryBindings(DirectExchange retryExchange, List<Queue> retryQueues) {
        List<Binding> bindings = new ArrayList<>();
        
        for (Queue queue : retryQueues) {
            Binding binding = BindingBuilder
                    .bind(queue)
                    .to(retryExchange)
                    .with(queue.getName());
            bindings.add(binding);
        }
        
        return bindings;
    }

    // === Additional binding for retry routing key ===
    @Bean
    public Binding retryToMainBinding() {
        return BindingBuilder
                .bind(bookingEventsQueue())
                .to(bookingEventsExchange())
                .with(getRetryReturnRoutingKey());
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

    // === Listener Container Factory ===
    @Bean
    public org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory rabbitListenerContainerFactory(
            ConnectionFactory connectionFactory) {
        var factory = new org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(jsonMessageConverter());
        factory.setDefaultRequeueRejected(false); // Don't requeue on exception - we handle retry manually
        factory.setAcknowledgeMode(org.springframework.amqp.core.AcknowledgeMode.AUTO);
        return factory;
    }
}
