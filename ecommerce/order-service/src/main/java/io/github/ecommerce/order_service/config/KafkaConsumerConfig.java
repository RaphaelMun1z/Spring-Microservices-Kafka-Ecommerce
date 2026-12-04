package io.github.ecommerce.order_service.config;

import io.github.ecommerce.order_service.messaging.events.PaymentCompletedEvent;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JacksonJsonDeserializer;

@Configuration
public class KafkaConsumerConfig {
    private final KafkaProperties kafkaProperties;

    public KafkaConsumerConfig(KafkaProperties kafkaProperties) {
        this.kafkaProperties = kafkaProperties;
    }

    @Bean
    public ConsumerFactory<String, PaymentCompletedEvent>
    paymentCompletedConsumerFactory() {
        return new DefaultKafkaConsumerFactory<>(
            kafkaProperties.buildConsumerProperties(),
            () -> new ErrorHandlingDeserializer<>(
                new StringDeserializer()
            ),
            () -> new ErrorHandlingDeserializer<>(
                new JacksonJsonDeserializer<>(
                    PaymentCompletedEvent.class,
                    false
                )
            )
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, PaymentCompletedEvent>
    paymentCompletedListenerFactory() {

        var factory =
            new ConcurrentKafkaListenerContainerFactory<String, PaymentCompletedEvent>();

        factory.setConsumerFactory(paymentCompletedConsumerFactory());

        factory.setConcurrency(
            kafkaProperties.getListener().getConcurrency()
        );

        factory.getContainerProperties().setAckMode(
            ContainerProperties.AckMode.RECORD
        );

        return factory;
    }
}