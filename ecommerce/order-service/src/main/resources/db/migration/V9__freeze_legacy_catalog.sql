CREATE FUNCTION reject_legacy_catalog_write() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Catalogo migrado para Product Service';
END;
$$;
CREATE TRIGGER legacy_catalog_prices_read_only BEFORE INSERT OR UPDATE OR DELETE OR TRUNCATE
    ON catalog_prices FOR EACH STATEMENT EXECUTE FUNCTION reject_legacy_catalog_write();
CREATE TRIGGER legacy_catalog_categories_read_only BEFORE INSERT OR UPDATE OR DELETE OR TRUNCATE
    ON catalog_categories FOR EACH STATEMENT EXECUTE FUNCTION reject_legacy_catalog_write();
