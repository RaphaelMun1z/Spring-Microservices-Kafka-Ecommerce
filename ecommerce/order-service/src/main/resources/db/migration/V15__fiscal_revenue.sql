CREATE TABLE fiscal_revenue_entries (
    id uuid PRIMARY KEY,
    source_reference varchar(160) NOT NULL,
    source varchar(20) NOT NULL CHECK (source IN ('ECOMMERCE', 'EXTERNAL')),
    order_id varchar(36) REFERENCES orders(id),
    activity varchar(20) NOT NULL CHECK (activity IN ('TRADE', 'INDUSTRY', 'SERVICE')),
    recognized_on date NOT NULL,
    amount numeric(14,2) NOT NULL CHECK (amount > 0),
    fiscal_document boolean NOT NULL,
    reverses_entry_id uuid REFERENCES fiscal_revenue_entries(id),
    actor varchar(255) NOT NULL,
    recorded_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (source, source_reference),
    CHECK ((source = 'ECOMMERCE' AND order_id IS NOT NULL) OR (source = 'EXTERNAL' AND order_id IS NULL)),
    CHECK (reverses_entry_id IS NULL OR reverses_entry_id <> id)
);
CREATE INDEX fiscal_revenue_period_idx ON fiscal_revenue_entries(recognized_on, id);
CREATE INDEX fiscal_revenue_reversal_idx ON fiscal_revenue_entries(reverses_entry_id);
CREATE INDEX fiscal_revenue_order_idx ON fiscal_revenue_entries(order_id);
