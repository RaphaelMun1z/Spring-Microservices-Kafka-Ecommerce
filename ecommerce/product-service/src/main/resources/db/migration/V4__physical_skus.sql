CREATE TABLE catalog_families (
    id varchar(100) PRIMARY KEY,
    name varchar(160) NOT NULL CHECK (length(trim(name)) > 0),
    description varchar(2000)
);

ALTER TABLE catalog_prices ADD COLUMN family_id varchar(100) REFERENCES catalog_families(id);
ALTER TABLE catalog_prices ADD COLUMN brand varchar(160);
ALTER TABLE catalog_prices ADD COLUMN weight_grams integer CHECK (weight_grams > 0);
ALTER TABLE catalog_prices ADD COLUMN length_mm integer CHECK (length_mm > 0);
ALTER TABLE catalog_prices ADD COLUMN width_mm integer CHECK (width_mm > 0);
ALTER TABLE catalog_prices ADD COLUMN height_mm integer CHECK (height_mm > 0);
ALTER TABLE catalog_prices ADD COLUMN ncm varchar(8) CHECK (ncm ~ '^[0-9]{8}$' AND ncm <> '00000000');
ALTER TABLE catalog_prices ADD COLUMN gtin varchar(14) CHECK (gtin ~ '^([0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})$');
CREATE INDEX catalog_prices_family_idx ON catalog_prices(family_id, active, product_id);

CREATE TABLE catalog_sku_attributes (
    product_id varchar(100) NOT NULL REFERENCES catalog_prices(product_id),
    attribute_name varchar(80) NOT NULL,
    attribute_value varchar(160) NOT NULL,
    PRIMARY KEY (product_id, attribute_name)
);

CREATE TABLE catalog_sku_images (
    product_id varchar(100) NOT NULL REFERENCES catalog_prices(product_id),
    image_position integer NOT NULL CHECK (image_position >= 0),
    image_url varchar(2048) NOT NULL,
    PRIMARY KEY (product_id, image_position)
);
