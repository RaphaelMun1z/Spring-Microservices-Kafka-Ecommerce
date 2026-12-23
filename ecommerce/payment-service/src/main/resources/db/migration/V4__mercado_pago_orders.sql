ALTER TABLE payments
    ADD COLUMN buyer_subject varchar(100),
    ADD COLUMN registration_event_id varchar(36),
    ADD COLUMN cancellation_event_id varchar(36),
    ADD COLUMN provider_environment varchar(20),
    ADD COLUMN checkout_started_at timestamptz,
    ADD COLUMN provider_order_id varchar(64) UNIQUE,
    ADD COLUMN provider_payment_id varchar(64) UNIQUE,
    ADD COLUMN provider_status varchar(40),
    ADD COLUMN provider_status_detail varchar(100),
    ADD COLUMN provider_updated_at timestamptz,
    ADD COLUMN reconcile_after timestamptz,
    ADD COLUMN reversal_attempts integer NOT NULL DEFAULT 0,
    ADD COLUMN reversal_operation varchar(10),
    ADD COLUMN pix_code text,
    ADD COLUMN pix_qr_code_base64 text;

ALTER TABLE payments DROP CONSTRAINT payments_status_check;
ALTER TABLE payments ADD CONSTRAINT payments_status_check
    CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED', 'CANCELLED', 'REFUNDED'));

CREATE INDEX payments_reconcile_idx ON payments(reconcile_after, id)
    WHERE checkout_started_at IS NOT NULL;

CREATE TABLE mercado_pago_notifications (
    provider_order_id varchar(64) PRIMARY KEY,
    received_at timestamptz NOT NULL DEFAULT now(),
    attempts integer NOT NULL DEFAULT 0,
    next_attempt_at timestamptz DEFAULT now()
);
