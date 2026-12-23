CREATE TABLE payments (
    id varchar(36) PRIMARY KEY,
    order_id varchar(100) NOT NULL UNIQUE,
    amount numeric(14,2) NOT NULL CHECK (amount > 0),
    method varchar(30) NOT NULL,
    status varchar(30) NOT NULL CHECK (status IN ('PENDING', 'COMPLETED', 'FAILED', 'CANCELLED')),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL
);
