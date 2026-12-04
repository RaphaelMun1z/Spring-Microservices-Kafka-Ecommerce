package io.github.ecommerce.inventory_service.config;

import io.github.ecommerce.inventory_service.messaging.events.OrderCreatedEvent;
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
    public ConsumerFactory<String, OrderCreatedEvent>
    orderCreatedConsumerFactory() {
        return new DefaultKafkaConsumerFactory<>(
            kafkaProperties.buildConsumerProperties(),
            () -> new ErrorHandlingDeserializer<>(
                new StringDeserializer()
            ),
            () -> new ErrorHandlingDeserializer<>(
                new JacksonJsonDeserializer<>(
                    OrderCreatedEvent.class,
                    false
                )
            )
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, OrderCreatedEvent>
    orderCreatedListenerFactory() {

        var factory =
            new ConcurrentKafkaListenerContainerFactory<String, OrderCreatedEvent>();

        factory.setConsumerFactory(orderCreatedConsumerFactory());

        factory.setConcurrency(
            kafkaProperties.getListener().getConcurrency()
        );

        factory.getContainerProperties().setAckMode(
            ContainerProperties.AckMode.RECORD
        );

        return factory;
    }
}