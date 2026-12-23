CREATE TABLE order_addresses (
    order_id varchar(36) NOT NULL REFERENCES orders(id),
    address_kind varchar(10) NOT NULL CHECK (address_kind IN ('SHIPPING', 'BILLING')),
    address_id uuid NOT NULL,
    recipient varchar(160) NOT NULL,
    street varchar(200) NOT NULL,
    number varchar(40) NOT NULL,
    complement varchar(160),
    district varchar(120),
    city varchar(120) NOT NULL,
    region varchar(120) NOT NULL,
    postal_code varchar(24) NOT NULL,
    country_code varchar(2) NOT NULL,
    PRIMARY KEY (order_id, address_kind)
);
