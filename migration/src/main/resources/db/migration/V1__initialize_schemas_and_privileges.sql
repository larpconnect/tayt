-- Declarative three-schema ownership and least-privilege baseline (ADR-0006).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- Role search_path defaults are provisioned by cluster initialization (05-roles.sh).

CREATE SCHEMA IF NOT EXISTS tayt AUTHORIZATION tayt;
CREATE SCHEMA IF NOT EXISTS tayt_admin AUTHORIZATION tayt;
CREATE SCHEMA IF NOT EXISTS tayt_user AUTHORIZATION tayt;

REVOKE ALL ON SCHEMA tayt, tayt_admin, tayt_user FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;

GRANT USAGE ON SCHEMA tayt TO tayt_admin, tayt_user;
GRANT USAGE ON SCHEMA tayt_admin TO tayt_admin, tayt_user;
GRANT USAGE ON SCHEMA tayt_user TO tayt_admin, tayt_user;

ALTER DEFAULT PRIVILEGES FOR ROLE tayt
    REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_admin
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO tayt_admin;
ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_admin
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO tayt_admin;
ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_admin
    GRANT EXECUTE ON FUNCTIONS TO tayt_admin;

ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_user
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO tayt_admin, tayt_user;
ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_user
    GRANT USAGE, SELECT, UPDATE ON SEQUENCES TO tayt_admin, tayt_user;
ALTER DEFAULT PRIVILEGES FOR ROLE tayt IN SCHEMA tayt_user
    GRANT EXECUTE ON FUNCTIONS TO tayt_admin, tayt_user;
