package io.github.ecommerce.order_service.services;

import io.github.ecommerce.order_service.entities.DiscountRule;
import io.github.ecommerce.order_service.entities.DiscountRule.Definition;
import io.github.ecommerce.order_service.entities.OrderItem;
import io.github.ecommerce.order_service.entities.PricingSnapshot;
import io.github.ecommerce.order_service.entities.PricingSnapshot.AppliedDiscount;
import io.github.ecommerce.order_service.entities.PricingSnapshot.LineDiscount;
import io.github.ecommerce.order_service.exceptions.models.BusinessException;
import io.github.ecommerce.order_service.exceptions.models.NotFoundException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PricingService {
    private static final BigDecimal ZERO = new BigDecimal("0.00");
    private final JdbcTemplate jdbc;

    public PricingService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public DiscountRule create(Definition definition) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
            insert into discount_rules (id, name, coupon_code, kind, value, product_id, minimum_quantity,
                minimum_subtotal, starts_at, ends_at, stackable, max_uses, max_uses_per_customer)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, id, definition.name(), definition.couponCode(), definition.kind().name(), definition.value(),
            definition.productId(), definition.minimumQuantity(), definition.minimumSubtotal(),
            Timestamp.from(definition.startsAt()), Timestamp.from(definition.endsAt()), definition.stackable(),
            definition.maxUses(), definition.maxUsesPerCustomer());
        return new DiscountRule(id, true, definition);
    }

    @Transactional
    public DiscountRule update(String id, Definition definition) {
        int changed = jdbc.update("""
            update discount_rules set name = ?, coupon_code = ?, kind = ?, value = ?, product_id = ?,
                minimum_quantity = ?, minimum_subtotal = ?, starts_at = ?, ends_at = ?, stackable = ?,
                max_uses = ?, max_uses_per_customer = ? where id = ?
            """, definition.name(), definition.couponCode(), definition.kind().name(), definition.value(),
            definition.productId(), definition.minimumQuantity(), definition.minimumSubtotal(),
            Timestamp.from(definition.startsAt()), Timestamp.from(definition.endsAt()), definition.stackable(),
            definition.maxUses(), definition.maxUsesPerCustomer(), id);
        if (changed == 0) throw new NotFoundException("Regra de desconto não encontrada.");
        return jdbc.queryForObject("select * from discount_rules where id = ?", this::mapRule, id);
    }

    @Transactional(readOnly = true)
    public Page<DiscountRule> list(int page, int size) {
        if (page < 0 || size < 1 || size > 100) throw new BusinessException("Paginacao invalida.");
        var pageable = PageRequest.of(page, size);
        var rows = jdbc.query("select * from discount_rules order by starts_at desc, id limit ? offset ?",
            this::mapRule, size, pageable.getOffset());
        long count = jdbc.queryForObject("select count(*) from discount_rules", Long.class);
        return new PageImpl<>(rows, pageable, count);
    }

    @Transactional
    public void deactivate(String id) {
        if (jdbc.update("update discount_rules set active = false where id = ?", id) == 0) {
            throw new NotFoundException("Regra de desconto nao encontrada.");
        }
    }

    /** Runs inside the checkout transaction. Locks serialize usage-limit checks and reservation inserts. */
    public PricingSnapshot calculate(List<OrderItem> items, String couponCode, String customerKey) {
        Instant now = Instant.now();
        var rules = jdbc.query("""
            select * from discount_rules where active and starts_at <= ? and ends_at > ?
            and (coupon_code is null or coupon_code = ?) order by id for update
            """, this::mapRule, Timestamp.from(now), Timestamp.from(now), couponCode);
        // A checkout may have waited for another transaction to reserve a limited rule.
        Instant lockedAt = Instant.now();
        rules = rules.stream().filter(rule -> rule.definition().endsAt().isAfter(lockedAt)).toList();
        var bases = items.stream().map(OrderItem::getSubtotal).toList();
        BigDecimal subtotal = sum(bases);
        DiscountRule coupon = null;
        if (couponCode != null) {
            coupon = rules.stream().filter(rule -> couponCode.equals(rule.definition().couponCode()))
                .findFirst().orElseThrow(() -> new BusinessException("Cupom indisponivel."));
            if (!eligible(coupon, items, bases, customerKey)) throw new BusinessException("Cupom indisponivel.");
            if (coupon.definition().kind() == DiscountRule.Kind.FREE_SHIPPING) {
                throw new BusinessException("Cupom de frete exige cotacao de entrega valida.");
            }
        }
        List<AppliedDiscount> best = List.of();
        if (coupon != null) {
            best = List.of(apply(coupon, items, bases));
            if (total(best).signum() == 0) throw new BusinessException("Cupom sem desconto aplicavel.");
        }
        for (DiscountRule rule : rules) {
            if (rule.definition().couponCode() != null || !eligible(rule, items, bases, customerKey)) continue;
            if (coupon != null && !(coupon.definition().stackable() && rule.definition().stackable())) continue;
            AppliedDiscount promotion = apply(rule, items, bases);
            if (promotion.amount().signum() == 0) continue;
            List<AppliedDiscount> candidate = List.of(promotion);
            if (coupon != null) {
                var remaining = new ArrayList<>(bases);
                promotion.lines().forEach(line -> remaining.set(line.itemPosition(),
                    remaining.get(line.itemPosition()).subtract(line.amount())));
                AppliedDiscount combinedCoupon = apply(coupon, items, remaining);
                if (combinedCoupon.amount().signum() == 0) continue;
                candidate = List.of(promotion, combinedCoupon);
            }
            if (total(candidate).compareTo(total(best)) > 0) best = candidate;
        }
        BigDecimal discount = total(best);
        return new PricingSnapshot(subtotal, discount, null, ZERO, subtotal.subtract(discount), couponCode, best);
    }

    public void reserve(String orderId, String customerKey, PricingSnapshot pricing) {
        for (AppliedDiscount discount : pricing.discounts()) {
            jdbc.update("insert into discount_uses (rule_id, order_id, customer_key) values (?, ?, ?)",
                discount.ruleId(), orderId, customerKey);
        }
    }

    public void release(String orderId) {
        jdbc.update("update discount_uses set released_at = now() where order_id = ? and released_at is null", orderId);
    }

    private boolean eligible(DiscountRule rule, List<OrderItem> items, List<BigDecimal> bases, String customerKey) {
        Definition d = rule.definition();
        long quantity = 0;
        BigDecimal eligibleSubtotal = ZERO;
        for (int i = 0; i < items.size(); i++) {
            if (matches(d, items.get(i))) {
                quantity += items.get(i).getQuantity();
                eligibleSubtotal = eligibleSubtotal.add(bases.get(i));
            }
        }
        if (quantity < d.minimumQuantity() || eligibleSubtotal.compareTo(d.minimumSubtotal()) < 0) return false;
        if (d.maxUses() != null && jdbc.queryForObject("""
            select count(*) from discount_uses where rule_id = ? and released_at is null
            """, Long.class, rule.id()) >= d.maxUses()) return false;
        return d.maxUsesPerCustomer() == null || customerKey != null && jdbc.queryForObject("""
            select count(*) from discount_uses where rule_id = ? and customer_key = ? and released_at is null
            """, Long.class, rule.id(), customerKey) < d.maxUsesPerCustomer();
    }

    private AppliedDiscount apply(DiscountRule rule, List<OrderItem> items, List<BigDecimal> bases) {
        Definition d = rule.definition();
        var eligibleBases = new ArrayList<BigDecimal>();
        for (int i = 0; i < items.size(); i++) eligibleBases.add(matches(d, items.get(i)) ? bases.get(i) : ZERO);
        BigDecimal base = sum(eligibleBases);
        BigDecimal amount = d.kind() == DiscountRule.Kind.PERCENT
            ? base.multiply(d.value()).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
            : d.value().min(base);
        // Allocate proportionally by cumulative cents, so every line is capped and the sum is exact.
        var lines = new ArrayList<LineDiscount>();
        BigDecimal accumulatedBase = ZERO;
        BigDecimal distributed = ZERO;
        if (amount.signum() > 0) {
            for (int i = 0; i < eligibleBases.size(); i++) {
                accumulatedBase = accumulatedBase.add(eligibleBases.get(i));
                BigDecimal cumulative = amount.multiply(accumulatedBase).divide(base, 2, RoundingMode.DOWN);
                BigDecimal share = cumulative.subtract(distributed);
                if (share.signum() > 0) lines.add(new LineDiscount(i, share));
                distributed = cumulative;
            }
        }
        return new AppliedDiscount(rule.id(), d.name(), d.couponCode(), d.kind(), d.value(), amount, lines);
    }

    private boolean matches(Definition d, OrderItem item) {
        return d.productId() == null || d.productId().equals(item.getProductId());
    }

    private BigDecimal sum(List<BigDecimal> values) {
        return values.stream().reduce(ZERO, BigDecimal::add);
    }

    private BigDecimal total(List<AppliedDiscount> discounts) {
        return discounts.stream().map(AppliedDiscount::amount).reduce(ZERO, BigDecimal::add);
    }

    private DiscountRule mapRule(ResultSet rs, int row) throws SQLException {
        var definition = new Definition(rs.getString("name"), rs.getString("coupon_code"),
            DiscountRule.Kind.valueOf(rs.getString("kind")), rs.getBigDecimal("value"), rs.getString("product_id"),
            rs.getInt("minimum_quantity"), rs.getBigDecimal("minimum_subtotal"), rs.getTimestamp("starts_at").toInstant(),
            rs.getTimestamp("ends_at").toInstant(), rs.getBoolean("stackable"),
            rs.getObject("max_uses", Integer.class), rs.getObject("max_uses_per_customer", Integer.class));
        return new DiscountRule(rs.getString("id"), rs.getBoolean("active"), definition);
    }
}
