package io.github.ecommerce.inventory_service.config;

import org.springframework.boot.kafka.autoconfigure.KafkaProperties;
import org.apache.kafka.common.TopicPartition;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerConsumerListener;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.util.backoff.FixedBackOff;

/** Consumidores v1 recebem JSON como texto, inclusive mensagens inválidas destinadas à DLT. */
@Configuration
@EnableScheduling
public class KafkaConsumerConfig {
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> sagaListenerFactory(
        KafkaProperties properties, KafkaTemplate<String, Object> kafka, MeterRegistry registry
    ) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        var consumers = new DefaultKafkaConsumerFactory<String, String>(properties.buildConsumerProperties());
        consumers.addListener(new MicrometerConsumerListener<>(registry));
        factory.setConsumerFactory(consumers);
        factory.setAutoStartup(properties.getListener().isAutoStartup());
        factory.setConcurrency(properties.getListener().getConcurrency());
        kafka.setObservationEnabled(true);
        factory.getContainerProperties().setObservationEnabled(true);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        var recoverer = new DeadLetterPublishingRecoverer(kafka,
            (record, exception) -> new TopicPartition(record.topic() + ".DLT", record.partition()));
        recoverer.setFailIfSendResultIsError(true);
        var handler = new DefaultErrorHandler(recoverer, new FixedBackOff(1000L, 2L));
        handler.addNotRetryableExceptions(IllegalArgumentException.class);
        factory.setCommonErrorHandler(handler);
        return factory;
    }
}
