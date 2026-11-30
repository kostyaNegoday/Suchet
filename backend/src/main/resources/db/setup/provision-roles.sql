SELECT pg_advisory_xact_lock(30520261129);

DO $roles$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'suchet_migration') THEN
        CREATE ROLE suchet_migration;
    END IF;
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'suchet_app') THEN
        CREATE ROLE suchet_app;
    END IF;
END
$roles$;

ALTER ROLE suchet_migration LOGIN NOSUPERUSER NOCREATEROLE NOCREATEDB NOREPLICATION NOBYPASSRLS;
ALTER ROLE suchet_app LOGIN NOSUPERUSER NOCREATEROLE NOCREATEDB NOREPLICATION NOBYPASSRLS;
ALTER DATABASE suchet OWNER TO suchet_migration;
REVOKE ALL ON DATABASE suchet FROM PUBLIC;
GRANT CONNECT ON DATABASE suchet TO suchet_app;
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO suchet_app;

-- Legacy volumes have the application tables and Flyway history owned by the bootstrap account.
DO $ownership$
DECLARE
    relation record;
BEGIN
    FOR relation IN
        SELECT c.relname
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        JOIN pg_roles r ON r.oid = c.relowner
        WHERE n.nspname = 'public' AND r.rolname = 'suchet' AND c.relkind IN ('r', 'p')
    LOOP
        EXECUTE format('ALTER TABLE public.%I OWNER TO suchet_migration', relation.relname);
    END LOOP;

    -- A table ownership change also transfers its identity and owned sequences.
    FOR relation IN
        SELECT c.relname
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        JOIN pg_roles r ON r.oid = c.relowner
        WHERE n.nspname = 'public' AND r.rolname = 'suchet' AND c.relkind = 'S'
    LOOP
        EXECUTE format('ALTER SEQUENCE public.%I OWNER TO suchet_migration', relation.relname);
    END LOOP;
END
$ownership$;
