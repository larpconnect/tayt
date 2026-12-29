-- Declarative 3NF-5NF Instance Admin grants and multi-tenant Studio onboarding tables
-- (ADR-0006, ADR-0009, ADR-0011, ADR-0014, ADR-0017).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- All table references are explicitly schema-qualified across `tayt_admin` and `tayt_user`.

-- ---------------------------------------------------------------------------
-- Platform-administered Instance Admin grants (`tayt_admin`)
-- `tayt_user` inherits zero table privileges on `tayt_admin` (V1 defaults) and receives
-- an explicit opt-in read-only `SELECT` grant with own-row forced RLS below.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.instance_admins (
    user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    granted_at TIMESTAMPTZ NOT NULL
);

-- ---------------------------------------------------------------------------
-- Multi-tenant 3NF-5NF Studio identity, 1:0..1 description, and admin tables (`tayt_user`)
-- Zero sequential columns and zero nullable columns; direct `tayt_user` writes are revoked
-- below so registration mode, onboarding completion, and ownership quotas remain enforced
-- atomically through `@AdminDatabase` (`tayt_admin`).
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_user.studios (
    id UUID PRIMARY KEY,
    public_id UUID NOT NULL UNIQUE,
    display_name TEXT NOT NULL,
    alias TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT studios_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7),
    CONSTRAINT studios_public_id_uuidv4_check
        CHECK (uuid_extract_version(public_id) IS NOT DISTINCT FROM 4),
    CONSTRAINT studios_display_name_check
        CHECK (
            display_name = btrim(display_name)
            AND length(display_name) BETWEEN 1 AND 120
            AND display_name !~ '[\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        ),
    CONSTRAINT studios_alias_check
        CHECK (
            length(alias) BETWEEN 3 AND 63
            AND alias ~ '^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$'
            AND alias NOT IN (
                'admin',
                'api',
                'auth',
                'healthz',
                'login',
                'logout',
                'me',
                'new',
                'pronoun-presets',
                'pronounpresets',
                'session',
                'studio-invites',
                'studio-requests',
                'studios',
                'users',
                'well-known'
            )
            AND alias !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
            AND alias !~ '^[0-9a-f]{32}$'
        ),
    CONSTRAINT studios_updated_at_after_created_check
        CHECK (updated_at >= created_at)
);

CREATE INDEX idx_studios_created_at_public_id
    ON tayt_user.studios (created_at, public_id);

CREATE TABLE tayt_user.studio_descriptions (
    studio_id UUID PRIMARY KEY REFERENCES tayt_user.studios (id) ON DELETE CASCADE,
    description TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT studio_descriptions_description_check
        CHECK (
            description = btrim(description)
            AND btrim(description) <> ''
            AND description ~ '[^[:space:]]'
            AND length(description) <= 2000
            AND description !~ '[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_user.studio_admins (
    studio_id UUID NOT NULL REFERENCES tayt_user.studios (id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    granted_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (studio_id, user_id)
);

CREATE INDEX idx_studio_admins_user_id_studio_id
    ON tayt_user.studio_admins (user_id, studio_id);

-- ---------------------------------------------------------------------------
-- Explicit table privilege grants and defense-in-depth revocations (ADR-0006, ADR-0014, ADR-0017)
-- `tayt_user` receives read-only `SELECT` on `tayt_admin.instance_admins` and zero DML
-- write privileges on `tayt_user.{studios, studio_descriptions, studio_admins}`.
-- `tayt_admin` retains full DML across all four tables via V1 default privileges.
-- ---------------------------------------------------------------------------

GRANT SELECT ON TABLE tayt_admin.instance_admins TO tayt_user;

REVOKE INSERT, UPDATE, DELETE
    ON TABLE tayt_user.studios, tayt_user.studio_descriptions, tayt_user.studio_admins
    FROM tayt_user;

-- ---------------------------------------------------------------------------
-- Forced Row-Level Security on all four tables (ADR-0009, ADR-0014, ADR-0017)
-- `tayt` and `tayt_admin` carry NOBYPASSRLS, so explicit `TO tayt, tayt_admin`
-- policies preserve administrative bootstrap/creation writes and `tayt`-owned FK cascades.
-- `tayt_user` fails closed (0 rows when unset, cast error on non-UUID) on `tayt.current_user_id`.
-- `tayt_user.studio_admins` uses non-recursive own-row visibility (zero self-subqueries).
-- ---------------------------------------------------------------------------

ALTER TABLE tayt_admin.instance_admins ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.instance_admins FORCE ROW LEVEL SECURITY;

CREATE POLICY instance_admins_admin_all
    ON tayt_admin.instance_admins
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY instance_admins_user_select
    ON tayt_admin.instance_admins
    FOR SELECT
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.studios ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.studios FORCE ROW LEVEL SECURITY;

CREATE POLICY studios_admin_all
    ON tayt_user.studios
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studios_user_select
    ON tayt_user.studios
    FOR SELECT
    TO tayt_user
    USING (nullif(current_setting('tayt.current_user_id', true), '')::uuid IS NOT NULL);

ALTER TABLE tayt_user.studio_descriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.studio_descriptions FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_descriptions_admin_all
    ON tayt_user.studio_descriptions
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_descriptions_user_select
    ON tayt_user.studio_descriptions
    FOR SELECT
    TO tayt_user
    USING (nullif(current_setting('tayt.current_user_id', true), '')::uuid IS NOT NULL);

ALTER TABLE tayt_user.studio_admins ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.studio_admins FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_admins_admin_all
    ON tayt_user.studio_admins
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_admins_user_select
    ON tayt_user.studio_admins
    FOR SELECT
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);
