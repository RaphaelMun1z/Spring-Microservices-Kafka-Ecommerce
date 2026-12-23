#!/bin/sh
set -e
: "${ORDER_DB_PASSWORD:?ORDER_DB_PASSWORD required}"
: "${INVENTORY_DB_PASSWORD:?INVENTORY_DB_PASSWORD required}"
: "${PAYMENT_DB_PASSWORD:?PAYMENT_DB_PASSWORD required}"
: "${CUSTOMER_DB_PASSWORD:?CUSTOMER_DB_PASSWORD required}"
: "${PRODUCT_DB_PASSWORD:?PRODUCT_DB_PASSWORD required}"
psql -X --username "$POSTGRES_USER" --dbname postgres --set ON_ERROR_STOP=1 <<'SQL'
\set VERBOSITY terse
SELECT pg_advisory_lock(hashtextextended('ecommerce-bootstrap-v1', 0));
DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_database
        WHERE (datname = 'order_db' AND pg_get_userbyid(datdba) <> 'order_app')
           OR (datname = 'inventory_db' AND pg_get_userbyid(datdba) <> 'inventory_app')
           OR (datname = 'payment_db' AND pg_get_userbyid(datdba) <> 'payment_app')
           OR (datname = 'customer_db' AND pg_get_userbyid(datdba) <> 'customer_app')
           OR (datname = 'product_db' AND pg_get_userbyid(datdba) <> 'product_app')
    ) THEN
        RAISE EXCEPTION 'Banco de negócio existente possui outro proprietário';
    END IF;
    IF EXISTS (
        SELECT 1 FROM pg_roles
        WHERE rolname IN ('order_app', 'inventory_app', 'payment_app', 'customer_app', 'product_app')
          AND (rolsuper OR rolcreatedb OR rolcreaterole OR rolreplication OR rolbypassrls OR NOT rolcanlogin)
    ) THEN
        RAISE EXCEPTION 'Role de negócio existente possui configuração incompatível';
    END IF;
    IF EXISTS (
        SELECT 1 FROM pg_auth_members
        JOIN pg_roles ON pg_roles.oid = pg_auth_members.member
        WHERE rolname IN ('order_app', 'inventory_app', 'payment_app', 'customer_app', 'product_app')
    ) THEN
        RAISE EXCEPTION 'Role de negócio existente possui associação a outra role';
    END IF;
END $$;
\getenv order_password ORDER_DB_PASSWORD
\getenv inventory_password INVENTORY_DB_PASSWORD
\getenv payment_password PAYMENT_DB_PASSWORD
\getenv customer_password CUSTOMER_DB_PASSWORD
\getenv product_password PRODUCT_DB_PASSWORD
SELECT format('CREATE ROLE order_app LOGIN PASSWORD %L', :'order_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'order_app') \gexec
SELECT format('CREATE ROLE inventory_app LOGIN PASSWORD %L', :'inventory_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'inventory_app') \gexec
SELECT format('CREATE ROLE payment_app LOGIN PASSWORD %L', :'payment_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'payment_app') \gexec
SELECT format('CREATE ROLE customer_app LOGIN PASSWORD %L', :'customer_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'customer_app') \gexec
SELECT format('CREATE ROLE product_app LOGIN PASSWORD %L', :'product_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'product_app') \gexec
SELECT 'CREATE DATABASE product_db OWNER product_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'product_db') \gexec
SELECT 'CREATE DATABASE customer_db OWNER customer_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'customer_db') \gexec
SELECT 'CREATE DATABASE order_db OWNER order_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'order_db') \gexec
SELECT 'CREATE DATABASE inventory_db OWNER inventory_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'inventory_db') \gexec
SELECT 'CREATE DATABASE payment_db OWNER payment_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'payment_db') \gexec
REVOKE CONNECT ON DATABASE postgres FROM PUBLIC;
REVOKE CONNECT ON DATABASE template1 FROM PUBLIC;
REVOKE ALL ON DATABASE order_db FROM PUBLIC;
REVOKE ALL ON DATABASE inventory_db FROM PUBLIC;
REVOKE ALL ON DATABASE payment_db FROM PUBLIC;
REVOKE ALL ON DATABASE customer_db FROM PUBLIC;
REVOKE ALL ON DATABASE product_db FROM PUBLIC;
DO $$
BEGIN
    IF EXISTS (
        SELECT 1
        FROM (VALUES ('order_app', 'order_db'), ('inventory_app', 'inventory_db'),
                     ('payment_app', 'payment_db'), ('customer_app', 'customer_db'), ('product_app', 'product_db')) AS service(role_name, own_db)
        CROSS JOIN (VALUES ('order_db'), ('inventory_db'), ('payment_db'),
                           ('customer_db'), ('product_db'), ('postgres'), ('template1')) AS target(db_name)
        WHERE target.db_name <> service.own_db
          AND has_database_privilege(service.role_name::name, target.db_name, 'CONNECT')
    ) THEN
        RAISE EXCEPTION 'Role de negócio possui CONNECT explícito em banco de outro serviço';
    END IF;
END $$;
SELECT pg_advisory_unlock(hashtextextended('ecommerce-bootstrap-v1', 0));
SQL

# O job Compose usa TCP para verificar as credenciais existentes sem redefini-las.
if [ -n "${PGHOST:-}" ]; then
    PGPASSWORD="$ORDER_DB_PASSWORD" psql -X -w -U order_app -d order_db -Atqc 'SELECT 1' >/dev/null
    PGPASSWORD="$INVENTORY_DB_PASSWORD" psql -X -w -U inventory_app -d inventory_db -Atqc 'SELECT 1' >/dev/null
    PGPASSWORD="$PAYMENT_DB_PASSWORD" psql -X -w -U payment_app -d payment_db -Atqc 'SELECT 1' >/dev/null
    PGPASSWORD="$PRODUCT_DB_PASSWORD" psql -X -w -U product_app -d product_db -Atqc 'SELECT 1' >/dev/null
    PGPASSWORD="$CUSTOMER_DB_PASSWORD" psql -X -w -U customer_app -d customer_db -Atqc 'SELECT 1' >/dev/null
fi
