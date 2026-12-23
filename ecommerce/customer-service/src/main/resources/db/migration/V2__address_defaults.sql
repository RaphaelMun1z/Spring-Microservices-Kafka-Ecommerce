ALTER TABLE customer_addresses ADD COLUMN default_shipping boolean NOT NULL DEFAULT false;
ALTER TABLE customer_addresses ADD COLUMN default_billing boolean NOT NULL DEFAULT false;

ALTER TABLE customer_addresses ADD CONSTRAINT customer_addresses_default_shipping_check
    CHECK (NOT default_shipping OR (active AND purpose IN ('SHIPPING', 'BOTH')));
ALTER TABLE customer_addresses ADD CONSTRAINT customer_addresses_default_billing_check
    CHECK (NOT default_billing OR (active AND purpose IN ('BILLING', 'BOTH')));

CREATE UNIQUE INDEX customer_addresses_default_shipping_idx ON customer_addresses(subject) WHERE default_shipping;
CREATE UNIQUE INDEX customer_addresses_default_billing_idx ON customer_addresses(subject) WHERE default_billing;
