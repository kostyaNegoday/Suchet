DO $privileges$
DECLARE
    relation record;
BEGIN
    FOR relation IN
        SELECT c.relname
        FROM pg_class c
        JOIN pg_namespace n ON n.oid = c.relnamespace
        WHERE n.nspname = 'public' AND c.relowner = current_user::regrole
            AND c.relkind IN ('r', 'p') AND c.relname <> 'flyway_schema_history'
    LOOP
        EXECUTE format('GRANT SELECT, INSERT, UPDATE ON TABLE public.%I TO suchet_app', relation.relname);
        EXECUTE format('REVOKE DELETE ON TABLE public.%I FROM suchet_app', relation.relname);
    END LOOP;
END
$privileges$;

GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO suchet_app;
-- Hibernate deletes obsolete entries when an administrator changes a user's branch scope.
GRANT DELETE ON TABLE public.user_branch TO suchet_app;
REVOKE ALL ON TABLE public.flyway_schema_history FROM suchet_app;
REVOKE TEMPORARY ON DATABASE suchet FROM suchet_app;
