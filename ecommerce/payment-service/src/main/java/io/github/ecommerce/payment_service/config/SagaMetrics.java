package io.github.ecommerce.payment_service.config;

import io.github.ecommerce.payment_service.enums.PaymentStatusEnum;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** Métricas agregadas de persistência da Saga, sem dados de pedido ou de cliente. */
@Configuration
public class SagaMetrics {
    @Bean
    MeterBinder sagaOutboxMetrics(JdbcTemplate jdbc) {
        return registry -> {
            Gauge.builder("ecommerce.saga.outbox.pending", jdbc, db -> measure(db,
                "select count(*) from saga_outbox where published_at is null"))
                .description("Eventos aguardando confirmação de publicação Kafka").register(registry);
            Gauge.builder("ecommerce.saga.outbox.retry.pending", jdbc, db -> measure(db,
                "select count(*) from saga_outbox where published_at is null and attempts > 0"))
                .description("Eventos pendentes com tentativa anterior de envio").register(registry);
            Gauge.builder("ecommerce.saga.outbox.oldest.seconds", jdbc, db -> measure(db,
                "select coalesce(extract(epoch from now() - min(created_at)), 0) from saga_outbox where published_at is null"))
                .description("Idade da mensagem pendente mais antiga em segundos").register(registry);
            for (var status : PaymentStatusEnum.values()) {
                Gauge.builder("ecommerce.payments.count", jdbc, db -> measure(db,
                    "select count(*) from payments where status = ?", status.name()))
                    .tag("status", status.name()).register(registry);
            }
        };
    }

    private double measure(JdbcTemplate jdbc, String query, Object... args) {
        try {
            Double result = jdbc.queryForObject(query, Double.class, args);
            return result == null ? Double.NaN : result;
        } catch (DataAccessException exception) {
            return Double.NaN;
        }
    }
}
