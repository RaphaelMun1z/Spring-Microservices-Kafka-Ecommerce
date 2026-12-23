CREATE TABLE stock_adjustments (
    adjustment_id varchar(36) PRIMARY KEY,
    product_id varchar(100) NOT NULL REFERENCES inventory(product_id),
    delta integer NOT NULL CHECK (delta <> 0),
    resulting_quantity integer NOT NULL CHECK (resulting_quantity >= 0),
    created_at timestamptz NOT NULL DEFAULT now()
);
