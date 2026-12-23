CREATE TABLE catalog_prices (
    product_id varchar(100) PRIMARY KEY,
    unit_price numeric(14,2) NOT NULL CHECK (unit_price > 0)
);
CREATE TABLE orders (
    id varchar(36) PRIMARY KEY,
    customer_id varchar(100),
    idempotency_key varchar(100) UNIQUE,
    payment_method varchar(30) NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('CREATED', 'INVENTORY_RESERVED', 'COMPLETED', 'CANCELLATION_REQUESTED', 'CANCELLED')),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
CREATE TABLE order_items (
    id varchar(36) PRIMARY KEY,
    order_id varchar(36) NOT NULL REFERENCES orders(id),
    item_position integer,
    product_id varchar(100) NOT NULL,
    quantity integer NOT NULL CHECK (quantity > 0),
    unit_price numeric(14,2) NOT NULL CHECK (unit_price > 0)
);
CREATE INDEX order_items_order_idx ON order_items(order_id);
