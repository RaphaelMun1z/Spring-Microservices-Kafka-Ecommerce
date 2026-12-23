ALTER TABLE catalog_prices ADD COLUMN name varchar(160);
UPDATE catalog_prices SET name = product_id;
ALTER TABLE catalog_prices ALTER COLUMN name SET NOT NULL;
ALTER TABLE catalog_prices ADD COLUMN description varchar(2000);
ALTER TABLE catalog_prices ADD COLUMN active boolean NOT NULL DEFAULT true;
CREATE INDEX catalog_prices_active_idx ON catalog_prices(product_id) WHERE active;
