CREATE TABLE catalog_categories (
    id varchar(100) PRIMARY KEY,
    name varchar(160) NOT NULL CHECK (length(trim(name)) > 0)
);
CREATE TABLE catalog_prices (
    product_id varchar(100) PRIMARY KEY,
    unit_price numeric(14,2) NOT NULL CHECK (unit_price > 0),
    name varchar(160) NOT NULL,
    description varchar(2000),
    active boolean NOT NULL DEFAULT true,
    category_id varchar(100) REFERENCES catalog_categories(id)
);
CREATE INDEX catalog_prices_active_idx ON catalog_prices(product_id) WHERE active;
CREATE INDEX catalog_prices_category_idx ON catalog_prices(category_id, active);
CREATE TABLE catalog_import (
    source varchar(100) PRIMARY KEY,
    imported_at timestamptz NOT NULL DEFAULT now(),
    products bigint NOT NULL,
    categories bigint NOT NULL
);
