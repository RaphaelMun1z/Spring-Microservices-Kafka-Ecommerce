package io.github.ecommerce.order_service;

import io.github.ecommerce.order_service.messaging.SagaOutbox;
import io.github.ecommerce.order_service.messaging.events.SagaMessage;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

/** Requires a newly provisioned, empty validation database and a local Kafka broker. */
@EnabledIfEnvironmentVariable(named = "RUN_OUTBOX_ACK_TEST", matches = "true")
@SpringBootTest(properties = {
    "spring.datasource.url=${TEST_DATABASE_URL}",
    "spring.datasource.username=${TEST_DATABASE_USERNAME}",
    "spring.datasource.password=${TEST_DATABASE_PASSWORD}",
    "spring.kafka.listener.auto-startup=false"
})
class OutboxAckRecoveryTests {
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<String, Object> kafka;
    @Autowired JsonMapper json;
    @Autowired PlatformTransactionManager transactions;
    @Autowired Tracer tracer;
    @Autowired Propagator propagator;

    @Test
    void retriesSameMessageWhenDatabaseCommitFailsAfterKafkaAck() throws Exception {
        assertEquals(0, jdbc.queryForObject("select count(*) from saga_outbox", Integer.class),
            "Use a dedicated empty database, never a business database");
        var topic = "ecommerce.validation.outbox." + UUID.randomUUID();
        var bootstrap = System.getenv().getOrDefault("TEST_KAFKA_BOOTSTRAP", "127.0.0.1:9092");
        try (var admin = AdminClient.create(Map.of("bootstrap.servers", bootstrap))) {
            admin.createTopics(List.of(new NewTopic(topic, 1, (short) 1))).all().get(30, TimeUnit.SECONDS);
        }
        var message = SagaMessage.create("validation-" + UUID.randomUUID(), SagaMessage.Type.RESERVE,
            List.of(new SagaMessage.Item("fixture", 1)), java.math.BigDecimal.ONE, "PIX");
        jdbc.update("insert into saga_outbox(event_id, order_id, topic, message_type, payload) values (?, ?, ?, ?, ?)",
            message.eventId(), message.orderId(), topic, message.type().name(), json.writeValueAsString(message));

        // Nontransactional sequence makes the fault occur exactly once, after Kafka acknowledged the send.
        jdbc.execute("create sequence validation_ack_fault");
        jdbc.execute("""
            create function validation_ack_fault() returns trigger language plpgsql as $$
            begin
                if nextval('validation_ack_fault') = 1 then
                    raise exception 'validation: database failure after broker ack';
                end if;
                return new;
            end $$
            """);
        jdbc.execute("""
            create trigger validation_ack_fault before update of published_at on saga_outbox
            for each row execute function validation_ack_fault()
            """);
        var publisher = new SagaOutbox(jdbc, kafka, json, transactions, tracer, propagator, true);
        assertThrows(org.springframework.dao.DataAccessException.class, publisher::publishPending);
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where published_at is null", Integer.class));
        publisher.publishPending();
        assertEquals(1, jdbc.queryForObject("select count(*) from saga_outbox where published_at is not null", Integer.class));

        try (var consumer = new KafkaConsumer<String, String>(Map.of("bootstrap.servers", bootstrap,
            "key.deserializer", StringDeserializer.class, "value.deserializer", StringDeserializer.class,
            "enable.auto.commit", false))) {
            var partition = new TopicPartition(topic, 0);
            consumer.assign(List.of(partition));
            consumer.seekToBeginning(List.of(partition));
            var values = new ArrayList<SagaMessage>();
            long deadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
            while (values.size() < 2 && System.nanoTime() < deadline) {
                for (var record : consumer.poll(Duration.ofSeconds(1))) {
                    assertEquals(message.orderId(), record.key());
                    values.add(json.readValue(record.value(), SagaMessage.class));
                }
            }
            assertEquals(List.of(message, message), values);
        }
    }
}
