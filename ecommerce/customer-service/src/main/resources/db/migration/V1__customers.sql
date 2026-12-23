CREATE TABLE customer_profiles (
    subject varchar(255) PRIMARY KEY,
    display_name varchar(160) NOT NULL CHECK (length(trim(display_name)) > 0),
    phone varchar(40),
    updated_at timestamptz NOT NULL
);
CREATE TABLE customer_addresses (
    id uuid PRIMARY KEY,
    subject varchar(255) NOT NULL REFERENCES customer_profiles(subject),
    label varchar(80) NOT NULL,
    purpose varchar(20) NOT NULL CHECK (purpose IN ('SHIPPING', 'BILLING', 'BOTH')),
    recipient varchar(160) NOT NULL,
    street varchar(200) NOT NULL,
    number varchar(40) NOT NULL,
    complement varchar(160),
    district varchar(120),
    city varchar(120) NOT NULL,
    region varchar(120) NOT NULL,
    postal_code varchar(24) NOT NULL,
    country_code varchar(2) NOT NULL CHECK (country_code ~ '^[A-Z]{2}$'),
    active boolean NOT NULL DEFAULT true,
    updated_at timestamptz NOT NULL
);
CREATE INDEX customer_addresses_owner_idx ON customer_addresses(subject, active, id);
