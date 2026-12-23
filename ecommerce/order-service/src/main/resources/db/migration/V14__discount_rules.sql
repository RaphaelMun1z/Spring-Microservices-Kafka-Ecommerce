ALTER TABLE orders ADD COLUMN pricing_snapshot jsonb;

CREATE TABLE discount_rules (
    id varchar(36) PRIMARY KEY,
    name varchar(160) NOT NULL,
    coupon_code varchar(40) UNIQUE,
    kind varchar(20) NOT NULL CHECK (kind IN ('FIXED', 'PERCENT', 'FREE_SHIPPING')),
    value numeric(14,2),
    product_id varchar(100),
    minimum_quantity integer NOT NULL CHECK (minimum_quantity > 0),
    minimum_subtotal numeric(14,2) NOT NULL CHECK (minimum_subtotal >= 0),
    starts_at timestamptz NOT NULL,
    ends_at timestamptz NOT NULL CHECK (ends_at > starts_at),
    stackable boolean NOT NULL,
    max_uses integer CHECK (max_uses > 0),
    max_uses_per_customer integer CHECK (max_uses_per_customer > 0),
    active boolean NOT NULL DEFAULT true,
    CHECK ((kind = 'FREE_SHIPPING' AND value IS NULL AND coupon_code IS NOT NULL)
        OR (kind = 'FIXED' AND value > 0 AND value IS NOT NULL)
        OR (kind = 'PERCENT' AND value > 0 AND value <= 100 AND value IS NOT NULL))
);
CREATE INDEX discount_rules_validity_idx ON discount_rules(active, starts_at, ends_at);

CREATE TABLE discount_uses (
    rule_id varchar(36) NOT NULL REFERENCES discount_rules(id),
    order_id varchar(36) NOT NULL REFERENCES orders(id),
    customer_key varchar(110),
    reserved_at timestamptz NOT NULL DEFAULT now(),
    released_at timestamptz,
    PRIMARY KEY (rule_id, order_id)
);
CREATE INDEX discount_uses_order_idx ON discount_uses(order_id);
CREATE INDEX discount_uses_active_idx ON discount_uses(rule_id, customer_key) WHERE released_at IS NULL;
