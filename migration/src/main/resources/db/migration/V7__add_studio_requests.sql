-- Declarative 3NF-5NF Studio approval workflow, cross-table Alias reservation registry,
-- and dual-visibility moderation tables (ADR-0006, ADR-0009, ADR-0011, ADR-0014, ADR-0017,
-- ADR-0018, ADR-0019).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- All table references are explicitly schema-qualified across `tayt_admin` and `tayt_user`.

-- ---------------------------------------------------------------------------
-- Cross-table Alias supertype registry (`tayt_admin.reserved_studio_aliases`)
-- Serializes `[a-z]` non-UUID 3..63 kebab-case Alias claims across both active
-- `tayt_user.studios` and `PENDING` `tayt_admin.studio_request_open_aliases`
-- under PostgreSQL `READ COMMITTED` with zero `tayt_user` table privileges.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.reserved_studio_aliases (
    alias TEXT PRIMARY KEY,
    CONSTRAINT reserved_studio_aliases_alias_check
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
        )
);

INSERT INTO tayt_admin.reserved_studio_aliases (alias)
SELECT alias FROM tayt_user.studios;

ALTER TABLE tayt_user.studios
    ADD CONSTRAINT studios_alias_reserved_fk
        FOREIGN KEY (alias) REFERENCES tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT;

-- ---------------------------------------------------------------------------
-- Tier A: Requester-readable 3NF-5NF Studio request & lifecycle tables (`tayt_admin`)
-- Zero sequential columns and zero nullable columns; opt-in `GRANT SELECT ... TO tayt_user`
-- with own-row forced RLS keeps `GET /api/auth/session` and `GET /api/v1/studioRequests?mine=true`
-- 100% on `@Primary` `tayt_user` while prohibiting direct `tayt_user` DML writes.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.studio_requests (
    id UUID PRIMARY KEY,
    requested_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT,
    display_name TEXT NOT NULL,
    requested_alias TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT studio_requests_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7),
    CONSTRAINT studio_requests_display_name_check
        CHECK (
            display_name = btrim(display_name)
            AND length(display_name) BETWEEN 1 AND 120
            AND display_name !~ '[\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        ),
    CONSTRAINT studio_requests_requested_alias_check
        CHECK (
            length(requested_alias) BETWEEN 3 AND 63
            AND requested_alias ~ '^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$'
            AND requested_alias NOT IN (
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
            AND requested_alias !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'
            AND requested_alias !~ '^[0-9a-f]{32}$'
        )
);

CREATE INDEX idx_studio_requests_user_created_at_id
    ON tayt_admin.studio_requests (requested_by_user_id, created_at DESC, id DESC);

CREATE INDEX idx_studio_requests_created_at_id
    ON tayt_admin.studio_requests (created_at DESC, id DESC);

CREATE TABLE tayt_admin.studio_request_descriptions (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    description TEXT NOT NULL,
    CONSTRAINT studio_request_descriptions_description_check
        CHECK (
            description = btrim(description)
            AND btrim(description) <> ''
            AND description ~ '[^[:space:]]'
            AND length(description) <= 2000
            AND description !~ '[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_admin.studio_request_notes (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    request_note TEXT NOT NULL,
    CONSTRAINT studio_request_notes_request_note_check
        CHECK (
            request_note = btrim(request_note)
            AND btrim(request_note) <> ''
            AND request_note ~ '[^[:space:]]'
            AND length(request_note) <= 1000
            AND request_note !~ '[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_admin.studio_request_open_aliases (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    alias TEXT NOT NULL UNIQUE REFERENCES tayt_admin.reserved_studio_aliases (alias) ON DELETE RESTRICT
);

CREATE TABLE tayt_admin.studio_request_approvals (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT,
    approved_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE tayt_admin.studio_request_rejections (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    rejected_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE tayt_admin.studio_request_shared_rejection_reasons (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE,
    shared_reason TEXT NOT NULL,
    CONSTRAINT studio_request_shared_rejection_reasons_shared_reason_check
        CHECK (
            shared_reason = btrim(shared_reason)
            AND btrim(shared_reason) <> ''
            AND shared_reason ~ '[^[:space:]]'
            AND length(shared_reason) <= 500
            AND shared_reason !~ '[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_admin.studio_request_cancellations (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_requests (id) ON DELETE CASCADE,
    cancelled_at TIMESTAMPTZ NOT NULL
);

-- ---------------------------------------------------------------------------
-- Tier B: Strictly `tayt_admin`-isolated moderation actor & private-note tables
-- Zero table privileges granted to `tayt_user`; PostgreSQL denies direct userland
-- access (`42501 permission denied`) regardless of `tayt.current_user_id`.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.studio_request_approval_actors (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_approvals (request_id) ON DELETE CASCADE,
    approved_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT
);

CREATE TABLE tayt_admin.studio_request_rejection_actors (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE,
    rejected_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT
);

CREATE TABLE tayt_admin.studio_request_private_rejection_reasons (
    request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections (request_id) ON DELETE CASCADE,
    private_reason TEXT NOT NULL,
    CONSTRAINT studio_request_private_rejection_reasons_private_reason_check
        CHECK (
            private_reason = btrim(private_reason)
            AND btrim(private_reason) <> ''
            AND private_reason ~ '[^[:space:]]'
            AND length(private_reason) <= 1000
            AND private_reason !~ '[\u0000-\u0009\u000B-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

-- ---------------------------------------------------------------------------
-- Explicit opt-in read-only table privilege grants for Tier A tables (ADR-0014, ADR-0019)
-- `tayt_user` receives `SELECT` ONLY on the eight requester-readable tables and
-- zero privileges on `reserved_studio_aliases`, `studio_request_approval_actors`,
-- `studio_request_rejection_actors`, and `studio_request_private_rejection_reasons`.
-- ---------------------------------------------------------------------------

GRANT SELECT ON TABLE tayt_admin.studio_requests TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_descriptions TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_notes TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_open_aliases TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_approvals TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_rejections TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_shared_rejection_reasons TO tayt_user;
GRANT SELECT ON TABLE tayt_admin.studio_request_cancellations TO tayt_user;

-- ---------------------------------------------------------------------------
-- Forced Row-Level Security on all twelve tables (ADR-0009, ADR-0014, ADR-0019)
-- `tayt` and `tayt_admin` carry NOBYPASSRLS, so explicit `TO tayt, tayt_admin`
-- policies preserve administrative moderation writes and `tayt`-owned FK checks/cascades.
-- Tier A child tables enforce non-recursive own-row `FOR SELECT TO tayt_user` RLS
-- referencing `tayt_admin.studio_requests`.
-- ---------------------------------------------------------------------------

ALTER TABLE tayt_admin.reserved_studio_aliases ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.reserved_studio_aliases FORCE ROW LEVEL SECURITY;

CREATE POLICY reserved_studio_aliases_admin_all
    ON tayt_admin.reserved_studio_aliases
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_requests ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_requests FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_requests_admin_all
    ON tayt_admin.studio_requests
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_requests_user_select
    ON tayt_admin.studio_requests
    FOR SELECT
    TO tayt_user
    USING (requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_admin.studio_request_descriptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_descriptions FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_descriptions_admin_all
    ON tayt_admin.studio_request_descriptions
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_descriptions_user_select
    ON tayt_admin.studio_request_descriptions
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_notes ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_notes FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_notes_admin_all
    ON tayt_admin.studio_request_notes
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_notes_user_select
    ON tayt_admin.studio_request_notes
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_open_aliases ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_open_aliases FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_open_aliases_admin_all
    ON tayt_admin.studio_request_open_aliases
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_open_aliases_user_select
    ON tayt_admin.studio_request_open_aliases
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_approvals ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_approvals FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_approvals_admin_all
    ON tayt_admin.studio_request_approvals
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_approvals_user_select
    ON tayt_admin.studio_request_approvals
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_rejections ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_rejections FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_rejections_admin_all
    ON tayt_admin.studio_request_rejections
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_rejections_user_select
    ON tayt_admin.studio_request_rejections
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_shared_rejection_reasons ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_shared_rejection_reasons FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_shared_rejection_reasons_admin_all
    ON tayt_admin.studio_request_shared_rejection_reasons
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_shared_rejection_reasons_user_select
    ON tayt_admin.studio_request_shared_rejection_reasons
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_cancellations ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_cancellations FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_cancellations_admin_all
    ON tayt_admin.studio_request_cancellations
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY studio_request_cancellations_user_select
    ON tayt_admin.studio_request_cancellations
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_admin.studio_requests sr
            WHERE sr.id = request_id
              AND sr.requested_by_user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_admin.studio_request_approval_actors ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_approval_actors FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_approval_actors_admin_all
    ON tayt_admin.studio_request_approval_actors
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_request_rejection_actors ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_rejection_actors FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_rejection_actors_admin_all
    ON tayt_admin.studio_request_rejection_actors
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_request_private_rejection_reasons ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_request_private_rejection_reasons FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_request_private_rejection_reasons_admin_all
    ON tayt_admin.studio_request_private_rejection_reasons
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);
