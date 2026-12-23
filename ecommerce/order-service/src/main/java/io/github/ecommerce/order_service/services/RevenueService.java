package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.dtos.res.MeiRevenueReport;
import io.github.ecommerce.order_service.entities.RevenueEntry;
import io.github.ecommerce.order_service.entities.RevenueEntry.Activity;
import io.github.ecommerce.order_service.entities.RevenueEntry.Request;
import io.github.ecommerce.order_service.entities.RevenueEntry.Source;
import io.github.ecommerce.order_service.enums.OrderStatusEnum;
import io.github.ecommerce.order_service.repositories.OrderRepository;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.DuplicatedResourceException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RevenueService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final JdbcTemplate jdbc;
    private final OrderRepository orders;

    public RevenueService(JdbcTemplate jdbc, OrderRepository orders) {
        this.jdbc = jdbc;
        this.orders = orders;
    }

    @Transactional
    public RevenueEntry register(UUID id, Request request) {
        // Stable entry IDs serialize retries before the first insert.
        jdbc.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null, "revenue:" + id);
        var previous = jdbc.query("select * from fiscal_revenue_entries where id = ?", this::mapEntry, id);
        if (!previous.isEmpty()) {
            RevenueEntry entry = previous.getFirst();
            if (!entry.data().equals(request)) throw new DuplicatedResourceException("Registro já possui outros dados.");
            return entry;
        }
        if (request.reversesEntryId() != null) {
            validateReversal(request);
        } else if (request.source() == Source.ECOMMERCE) {
            validateOrder(request);
        }
        return jdbc.queryForObject("""
            insert into fiscal_revenue_entries (id, source_reference, source, order_id, activity, recognized_on,
                amount, fiscal_document, reverses_entry_id, actor) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) returning *
            """, this::mapEntry, id, request.sourceReference(), request.source().name(), request.orderId(),
            request.activity().name(), request.recognizedOn(), request.amount(), request.fiscalDocument(),
            request.reversesEntryId(), actor());
    }

    private void validateOrder(Request request) {
        var order = orders.lockById(request.orderId()).orElseThrow(() -> new NotFoundException("Pedido não encontrado."));
        LocalDate created = order.getCreatedAt().atZone(ZoneId.of("America/Sao_Paulo")).toLocalDate();
        if (!List.of(OrderStatusEnum.COMPLETED, OrderStatusEnum.REFUND_REQUESTED, OrderStatusEnum.REFUNDED)
            .contains(order.getStatus()) || request.recognizedOn().isBefore(created)) {
            throw new BusinessException("Receita de pedido exige operação financeira e estoque confirmados.");
        }
        BigDecimal recognized = jdbc.queryForObject("""
            select coalesce(sum(case when reverses_entry_id is null then amount else -amount end), 0)
            from fiscal_revenue_entries where order_id = ?
            """, BigDecimal.class, request.orderId());
        if (recognized.add(request.amount()).compareTo(order.getTotalAmount()) > 0) {
            throw new BusinessException("Receita registrada excede o valor do pedido.");
        }
    }

    private void validateReversal(Request request) {
        var originals = jdbc.query("select * from fiscal_revenue_entries where id = ? for update",
            this::mapEntry, request.reversesEntryId());
        if (originals.isEmpty()) throw new NotFoundException("Receita original não encontrada.");
        Request original = originals.getFirst().data();
        if (original.reversesEntryId() != null || original.source() != request.source() ||
            original.activity() != request.activity() || !original.fiscalDocument().equals(request.fiscalDocument()) ||
            !java.util.Objects.equals(original.orderId(), request.orderId()) ||
            request.recognizedOn().isBefore(original.recognizedOn())) {
            throw new BusinessException("Ajuste deve corresponder à receita original.");
        }
        BigDecimal reversed = jdbc.queryForObject("""
            select coalesce(sum(amount),0) from fiscal_revenue_entries where reverses_entry_id = ?
            """, BigDecimal.class, request.reversesEntryId());
        if (reversed.add(request.amount()).compareTo(original.amount()) > 0) {
            throw new BusinessException("Ajustes excedem a receita original.");
        }
    }

    @Transactional(readOnly = true)
    public Page<RevenueEntry> entries(int year, int page, int size) {
        validateYear(year);
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginação inválida.");
        LocalDate start = LocalDate.of(year, 1, 1);
        var pageable = PageRequest.of(page, size);
        var rows = jdbc.query("""
            select * from fiscal_revenue_entries where recognized_on >= ? and recognized_on < ?
            order by recognized_on desc, id limit ? offset ?
            """, this::mapEntry, start, start.plusYears(1), size, pageable.getOffset());
        long count = jdbc.queryForObject("""
            select count(*) from fiscal_revenue_entries where recognized_on >= ? and recognized_on < ?
            """, Long.class, start, start.plusYears(1));
        return new PageImpl<>(rows, pageable, count);
    }

    @Transactional(readOnly = true)
    public MeiRevenueReport report(int year, LocalDate openedOn) {
        validateYear(year);
        LocalDate start = LocalDate.of(year, 1, 1);
        LocalDate end = start.plusYears(1);
        if (openedOn == null || !openedOn.isBefore(end)) throw new BusinessException("Data de abertura incompatível com o ano.");
        if (jdbc.queryForObject("select count(*) from fiscal_revenue_entries where recognized_on < ?",
            Long.class, openedOn) > 0) throw new BusinessException("Existem receitas anteriores à data de abertura informada.");
        var buckets = jdbc.query("""
            select extract(month from recognized_on) as month, activity, fiscal_document,
                sum(case when reverses_entry_id is null then amount else 0 end) as revenue,
                sum(case when reverses_entry_id is not null then amount else 0 end) as reversals
            from fiscal_revenue_entries where recognized_on >= ? and recognized_on < ?
            group by month, activity, fiscal_document order by month, activity, fiscal_document
            """, (rs, row) -> new MonthlyBucket(rs.getInt("month"), new MeiRevenueReport.Bucket(
                Activity.valueOf(rs.getString("activity")), rs.getBoolean("fiscal_document"),
                rs.getBigDecimal("revenue").setScale(2), rs.getBigDecimal("reversals").setScale(2))), start, end);
        List<MeiRevenueReport.Month> months = new ArrayList<>();
        BigDecimal revenue = ZERO;
        BigDecimal reversals = ZERO;
        for (int month = 1; month <= 12; month++) {
            final int current = month;
            var groups = buckets.stream().filter(bucket -> bucket.month() == current).map(MonthlyBucket::bucket).toList();
            BigDecimal monthlyRevenue = groups.stream().map(MeiRevenueReport.Bucket::recognizedRevenue).reduce(ZERO, BigDecimal::add);
            BigDecimal monthlyReversals = groups.stream().map(MeiRevenueReport.Bucket::reversals).reduce(ZERO, BigDecimal::add);
            revenue = revenue.add(monthlyRevenue);
            reversals = reversals.add(monthlyReversals);
            months.add(new MeiRevenueReport.Month(month, monthlyRevenue, monthlyReversals,
                monthlyRevenue.subtract(monthlyReversals), groups));
        }
        BigDecimal total = revenue.subtract(reversals);
        BigDecimal limit = meiReferenceLimit(year, openedOn);
        return new MeiRevenueReport(year, openedOn, limit, year >= 2027, revenue, reversals, total,
            limit.subtract(total), total.multiply(BigDecimal.valueOf(100)).divide(limit, 2, RoundingMode.HALF_UP),
            total.compareTo(limit) > 0, months);
    }

    // LC 123/2006 and LC 238/2026: opening month counts in full. Future increases depend on the budget condition.
    static BigDecimal meiReferenceLimit(int year, LocalDate openedOn) {
        String annual = year <= 2026 ? "81000.00" : year == 2027 ? "110000.00" : "140000.00";
        if (openedOn.getYear() < year) return new BigDecimal(annual);
        String monthly = year <= 2026 ? "6750.00" : year == 2027 ? "9166.67" : "11666.67";
        return new BigDecimal(monthly).multiply(BigDecimal.valueOf(13 - openedOn.getMonthValue()));
    }

    private void validateYear(int year) {
        if (year < 2018 || year > 9998) throw new BusinessException("Ano fora do período suportado.");
    }

    private String actor() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication instanceof JwtAuthenticationToken jwt ? jwt.getToken().getSubject() : "local";
    }

    private RevenueEntry mapEntry(ResultSet rs, int row) throws SQLException {
        var data = new Request(rs.getString("source_reference"), Source.valueOf(rs.getString("source")),
            rs.getString("order_id"), Activity.valueOf(rs.getString("activity")), rs.getObject("recognized_on", LocalDate.class),
            rs.getBigDecimal("amount"), rs.getBoolean("fiscal_document"), rs.getObject("reverses_entry_id", UUID.class));
        return new RevenueEntry(rs.getObject("id", UUID.class), data, rs.getString("actor"), rs.getTimestamp("recorded_at").toInstant());
    }

    private record MonthlyBucket(int month, MeiRevenueReport.Bucket bucket) {}
}
