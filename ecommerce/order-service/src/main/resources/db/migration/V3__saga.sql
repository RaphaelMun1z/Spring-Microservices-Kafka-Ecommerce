CREATE TABLE saga_outbox (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id varchar(36) NOT NULL UNIQUE,
    order_id varchar(100) NOT NULL,
    topic varchar(100) NOT NULL,
    message_type varchar(40) NOT NULL,
    payload text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz,
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX saga_outbox_pending_idx ON saga_outbox(order_id, id) WHERE published_at IS NULL;
CREATE TABLE saga_inbox (
    event_id varchar(36) PRIMARY KEY,
    processed_at timestamptz NOT NULL DEFAULT now()
);
ALTER TABLE orders ADD COLUMN saga_managed boolean NOT NULL DEFAULT false;
ALTER TABLE orders ADD COLUMN failure_reason varchar(40);
ALTER TABLE orders DROP CONSTRAINT orders_status_check;
ALTER TABLE orders ADD CONSTRAINT orders_status_check CHECK (status IN (
    'CREATED', 'INVENTORY_RESERVED', 'AWAITING_PAYMENT', 'COMPLETED',
    'CANCELLATION_REQUESTED', 'CANCELLATION_BLOCKED', 'CANCELLED', 'FAILED'
));
