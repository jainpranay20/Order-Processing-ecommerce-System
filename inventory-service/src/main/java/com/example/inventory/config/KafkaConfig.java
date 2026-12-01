package com.example.inventory.config;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.CommonErrorHandler;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Kafka listener container configuration.
 *
 * Error handling strategy:
 *   - Retry up to 3 times with a 1-second pause between attempts (FixedBackOff).
 *   - After all retries are exhausted, publish the failed message to a Dead Letter
 *     Topic named "{original-topic}.DLT" via DeadLetterPublishingRecoverer.
 *   - The DLT message retains the original headers so the cause can be diagnosed.
 *
 * Manual acknowledgement (MANUAL_IMMEDIATE) is configured in application.yml.
 * The listener only calls ack.acknowledge() on success; on failure the message
 * is not acknowledged so Spring-Kafka can retry it.
 */
@Configuration
public class KafkaConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaConfig.class);

    /**
     * Error handler: 3 retries × 1 000 ms backoff, then DLT.
     *
     * FixedBackOff(interval, maxAttempts):
     *   interval     = 1 000 ms between retries
     *   maxAttempts  = 3  → 3 retry attempts after the first failure (4 total deliveries)
     */
    @Bean
    public CommonErrorHandler kafkaErrorHandler(KafkaTemplate<Object, Object> kafkaTemplate) {
        DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
            (ConsumerRecord<?, ?> record, Exception ex) -> {
                log.error("Sending failed record to DLT. topic={}, key={}, error={}",
                    record.topic(), record.key(), ex.getMessage());
                return new org.apache.kafka.common.TopicPartition(
                    record.topic() + ".DLT", record.partition());
            });

        DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 3));

        // Log each retry attempt
        handler.setRetryListeners((record, ex, deliveryAttempt) ->
            log.warn("Retry attempt {} for topic={}, key={}, error={}",
                deliveryAttempt, record.topic(), record.key(), ex.getMessage()));

        return handler;
    }

    /**
     * Listener container factory wired with the error handler above.
     * Spring Boot auto-configures the ConsumerFactory from application.yml properties.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> kafkaListenerContainerFactory(
            ConsumerFactory<String, String> consumerFactory,
            CommonErrorHandler kafkaErrorHandler) {

        ConcurrentKafkaListenerContainerFactory<String, String> factory =
            new ConcurrentKafkaListenerContainerFactory<>();
        factory.setConsumerFactory(consumerFactory);
        factory.setCommonErrorHandler(kafkaErrorHandler);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        return factory;
    }
}
