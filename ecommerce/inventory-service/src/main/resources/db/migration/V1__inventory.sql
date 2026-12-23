CREATE TABLE inventory (
    product_id varchar(100) PRIMARY KEY,
    available_quantity integer NOT NULL CHECK (available_quantity >= 0)
);
CREATE TABLE reservations (
    id varchar(36) PRIMARY KEY,
    order_id varchar(100) NOT NULL UNIQUE,
    status varchar(20) NOT NULL CHECK (status IN ('RESERVED', 'CONFIRMED', 'RELEASED')),
    reserved_at timestamptz NOT NULL
);
CREATE TABLE reservation_items (
    reservation_id varchar(36) NOT NULL REFERENCES reservations(id),
    product_id varchar(100) NOT NULL REFERENCES inventory(product_id),
    quantity integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, product_id)
);
