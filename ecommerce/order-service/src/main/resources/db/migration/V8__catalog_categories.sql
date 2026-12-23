CREATE TABLE catalog_categories (
    id varchar(100) PRIMARY KEY,
    name varchar(160) NOT NULL CHECK (length(trim(name)) > 0)
);
ALTER TABLE catalog_prices ADD COLUMN category_id varchar(100) REFERENCES catalog_categories(id);
CREATE INDEX catalog_prices_category_idx ON catalog_prices(category_id, active);
