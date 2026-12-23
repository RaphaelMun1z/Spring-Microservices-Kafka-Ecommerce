CREATE TABLE stock_locations (
    id varchar(100) PRIMARY KEY,
    name varchar(160) NOT NULL CHECK (length(trim(name)) > 0)
);
INSERT INTO stock_locations(id, name) VALUES ('principal', 'Estoque principal');

CREATE TABLE inventory_location_stock (
    product_id varchar(100) NOT NULL REFERENCES inventory(product_id),
    location_id varchar(100) NOT NULL REFERENCES stock_locations(id),
    condition varchar(20) NOT NULL CHECK (condition IN ('SELLABLE', 'OPEN_BOX', 'DAMAGED')),
    available_quantity integer NOT NULL CHECK (available_quantity >= 0),
    PRIMARY KEY (product_id, location_id, condition)
);
INSERT INTO inventory_location_stock(product_id, location_id, condition, available_quantity)
SELECT product_id, 'principal', 'SELLABLE', available_quantity FROM inventory;

CREATE TABLE reservation_allocations (
    reservation_id varchar(36) NOT NULL,
    product_id varchar(100) NOT NULL,
    location_id varchar(100) NOT NULL REFERENCES stock_locations(id),
    quantity integer NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (reservation_id, product_id, location_id),
    FOREIGN KEY (reservation_id, product_id) REFERENCES reservation_items(reservation_id, product_id)
);
INSERT INTO reservation_allocations(reservation_id, product_id, location_id, quantity)
SELECT reservation_id, product_id, 'principal', quantity FROM reservation_items;

ALTER TABLE stock_adjustments ADD COLUMN location_id varchar(100) NOT NULL DEFAULT 'principal' REFERENCES stock_locations(id);
ALTER TABLE stock_adjustments ADD COLUMN condition varchar(20) NOT NULL DEFAULT 'SELLABLE'
    CHECK (condition IN ('SELLABLE', 'OPEN_BOX', 'DAMAGED'));
