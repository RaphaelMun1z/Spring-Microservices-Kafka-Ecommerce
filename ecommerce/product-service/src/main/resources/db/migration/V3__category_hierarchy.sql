ALTER TABLE catalog_categories ADD COLUMN parent_id varchar(100) REFERENCES catalog_categories(id);
ALTER TABLE catalog_categories ADD CONSTRAINT catalog_category_parent_check CHECK (parent_id IS NULL OR parent_id <> id);
CREATE INDEX catalog_categories_parent_idx ON catalog_categories(parent_id);

CREATE TABLE catalog_product_additional_categories (
    product_id varchar(100) NOT NULL REFERENCES catalog_prices(product_id),
    category_id varchar(100) NOT NULL REFERENCES catalog_categories(id),
    PRIMARY KEY (product_id, category_id)
);
CREATE INDEX catalog_additional_categories_category_idx ON catalog_product_additional_categories(category_id, product_id);
