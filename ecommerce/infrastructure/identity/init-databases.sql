\getenv kratos_password KRATOS_DB_PASSWORD
\getenv hydra_password HYDRA_DB_PASSWORD
SELECT format('CREATE ROLE kratos_app LOGIN PASSWORD %L', :'kratos_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'kratos_app') \gexec
SELECT format('CREATE ROLE hydra_app LOGIN PASSWORD %L', :'hydra_password')
WHERE NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'hydra_app') \gexec
SELECT 'CREATE DATABASE kratos_db OWNER kratos_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'kratos_db') \gexec
SELECT 'CREATE DATABASE hydra_db OWNER hydra_app'
WHERE NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = 'hydra_db') \gexec
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_database
        WHERE (datname = 'kratos_db' AND pg_get_userbyid(datdba) <> 'kratos_app')
        OR (datname = 'hydra_db' AND pg_get_userbyid(datdba) <> 'hydra_app')) THEN
        RAISE EXCEPTION 'Banco Ory existente possui outro proprietário';
    END IF;
END $$;
REVOKE ALL ON DATABASE kratos_db FROM PUBLIC;
REVOKE ALL ON DATABASE hydra_db FROM PUBLIC;
