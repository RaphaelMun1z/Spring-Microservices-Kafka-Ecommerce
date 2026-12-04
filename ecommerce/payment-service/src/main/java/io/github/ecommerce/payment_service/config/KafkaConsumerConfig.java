package io.github.ecommerce.payment_service.config;

import io.github.ecommerce.payment_service.messaging.events.InventoryReservedEvent;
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
    public ConsumerFactory<String, InventoryReservedEvent>
    inventoryReservedConsumerFactory() {
        return new DefaultKafkaConsumerFactory<>(
            kafkaProperties.buildConsumerProperties(),
            () -> new ErrorHandlingDeserializer<>(
                new StringDeserializer()
            ),
            () -> new ErrorHandlingDeserializer<>(
                new JacksonJsonDeserializer<>(
                    InventoryReservedEvent.class,
                    false
                )
            )
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, InventoryReservedEvent>
    inventoryReservedListenerFactory() {

        var factory =
            new ConcurrentKafkaListenerContainerFactory<String, InventoryReservedEvent>();

        factory.setConsumerFactory(inventoryReservedConsumerFactory());

        factory.setConcurrency(
            kafkaProperties.getListener().getConcurrency()
        );

        factory.getContainerProperties().setAckMode(
            ContainerProperties.AckMode.RECORD
        );

        return factory;
    }
}