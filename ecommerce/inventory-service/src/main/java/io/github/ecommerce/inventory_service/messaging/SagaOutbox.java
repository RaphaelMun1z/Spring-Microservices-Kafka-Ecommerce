package io.github.ecommerce.inventory_service.messaging;

import io.github.ecommerce.inventory_service.messaging.events.SagaMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.Map;
import io.micrometer.tracing.Tracer;
import io.micrometer.tracing.propagation.Propagator;

@Component
public class SagaOutbox {
    private static final Logger logger = LoggerFactory.getLogger(SagaOutbox.class);
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, Object> kafka;
    private final JsonMapper json;
    private final TransactionTemplate transaction;
    private final boolean enabled;
    private final Tracer tracer;
    private final Propagator propagator;

    public SagaOutbox(JdbcTemplate jdbc, KafkaTemplate<String, Object> kafka, JsonMapper json,
                      PlatformTransactionManager manager, Tracer tracer, Propagator propagator,
                      @Value("${spring.kafka.listener.auto-startup:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.json = json;
        this.transaction = new TransactionTemplate(manager);
        this.enabled = enabled;
        this.tracer = tracer;
        this.propagator = propagator;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(String topic, SagaMessage message) {
        Map<String, String> context = new HashMap<>();
        var span = tracer.currentSpan();
        if (span != null) propagator.inject(span.context(), context, Map::put);
        jdbc.update("""
            insert into saga_outbox(event_id, order_id, topic, message_type, payload, traceparent)
            values (?, ?, ?, ?, ?, ?)
            """, message.eventId(), message.orderId(), topic, message.type().name(),
            json.writeValueAsString(message), context.get("traceparent"));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean accept(SagaMessage message) {
        return jdbc.update("insert into saga_inbox(event_id) values (?) on conflict do nothing",
            message.eventId()) == 1;
    }

    public SagaMessage decode(String key, String payload) {
        SagaMessage message = json.readValue(payload, SagaMessage.class);
        if (!message.orderId().equals(key)) {
            throw new IllegalArgumentException("Chave Kafka incompatível com o pedido.");
        }
        return message;
    }

    @Scheduled(fixedDelayString = "${ecommerce.outbox.poll-ms:500}")
    public void publishPending() {
        if (!enabled) {
            return;
        }
        for (int i = 0; i < 20; i++) {
            if (!Boolean.TRUE.equals(transaction.execute(status -> publishNext()))) {
                return;
            }
        }
    }

    private boolean publishNext() {
        var records = jdbc.query("""
            select o.id, o.event_id, o.order_id, o.topic, o.payload, o.traceparent
            from saga_outbox o
            where o.published_at is null and o.next_attempt_at <= now()
              and not exists (
                select 1 from saga_outbox previous
                where previous.order_id = o.order_id and previous.id < o.id
                  and previous.published_at is null
              )
            order by o.id limit 1 for update of o skip locked
            """, (rs, row) -> new Pending(rs.getLong("id"), rs.getString("event_id"),
            rs.getString("order_id"), rs.getString("topic"), rs.getString("payload"), rs.getString("traceparent")));
        if (records.isEmpty()) {
            return false;
        }
        Pending pending = records.getFirst();
        var span = pending.traceparent() == null ? tracer.nextSpan().name("outbox.publish").start() :
            propagator.extract(Map.of("traceparent", pending.traceparent()), Map::get).name("outbox.publish").start();
        try (var scope = tracer.withSpan(span)) {
            kafka.send(pending.topic(), pending.orderId(), pending.payload()).get(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            span.error(e);
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            span.error(e);
            jdbc.update("""
                update saga_outbox set attempts = attempts + 1,
                    next_attempt_at = now() + interval '5 seconds' where id = ?
                """, pending.id());
            logger.warn("Publicação pendente do evento {} ({})", pending.eventId(), e.getClass().getSimpleName());
            return false;
        } finally {
            span.end();
        }
        jdbc.update("update saga_outbox set published_at = now() where id = ?", pending.id());
        return true;
    }

    private record Pending(long id, String eventId, String orderId, String topic, String payload, String traceparent) {}
}
