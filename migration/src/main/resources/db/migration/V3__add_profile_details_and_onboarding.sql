-- Declarative 3NF-5NF user onboarding lifecycle, pronoun preset catalog,
-- and optional 1:0..1 profile fact projections (ADR-0006, ADR-0009, ADR-0011, ADR-0014).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- All table references are explicitly schema-qualified across `tayt_admin` and `tayt_user`.

-- ---------------------------------------------------------------------------
-- Platform-administered onboarding lifecycle and curated preset tables (`tayt_admin`)
-- `tayt_user` inherits zero table privileges on `tayt_admin` (V1 defaults) and receives
-- explicit read-only `SELECT` grants below.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.user_onboarding_completions (
    user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    completed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE tayt_admin.pronoun_presets (
    id UUID PRIMARY KEY,
    label TEXT NOT NULL UNIQUE,
    sort_order INTEGER NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT pronoun_presets_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7),
    CONSTRAINT pronoun_presets_label_trimmed_length_check
        CHECK (label = btrim(label) AND length(label) > 0 AND length(label) <= 100),
    CONSTRAINT pronoun_presets_sort_order_positive_check
        CHECK (sort_order > 0)
);

INSERT INTO tayt_admin.pronoun_presets (
    id,
    label,
    sort_order,
    created_at
) VALUES
    (
        '01a2afa5-ac00-7000-8000-000000000001'::uuid,
        'he/him',
        1,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000002'::uuid,
        'she/her',
        2,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000003'::uuid,
        'they/them',
        3,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000004'::uuid,
        'she/they',
        4,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000005'::uuid,
        'he/they',
        5,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000006'::uuid,
        'xe/xem/xyr',
        6,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000007'::uuid,
        'ask',
        7,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    ),
    (
        '01a2afa5-ac00-7000-8000-000000000008'::uuid,
        'any',
        8,
        TIMESTAMPTZ '2026-12-26T00:00:00Z'
    );

-- ---------------------------------------------------------------------------
-- Optional 1:0..1 user-owned profile fact projections (`tayt_user`)
-- Absence of a row represents an unset attribute; zero nullable columns.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_user.user_profile_pronouns (
    user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    pronouns TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT user_profile_pronouns_trimmed_length_check
        CHECK (pronouns = btrim(pronouns) AND length(pronouns) > 0 AND length(pronouns) <= 100)
);

CREATE TABLE tayt_user.user_profile_backgrounds (
    user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    background TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT user_profile_backgrounds_trimmed_length_check
        CHECK (
            background = btrim(background)
            AND length(background) > 0
            AND length(background) <= 2000
        )
);

-- ---------------------------------------------------------------------------
-- Explicit opt-in read-only grants for `tayt_user` on `tayt_admin` tables (ADR-0006, ADR-0014)
-- `tayt_user` receives zero INSERT, UPDATE, or DELETE privileges on `tayt_admin.*`.
-- ---------------------------------------------------------------------------

GRANT SELECT ON tayt_admin.user_onboarding_completions TO tayt_user;
GRANT SELECT ON tayt_admin.pronoun_presets TO tayt_user;

-- ---------------------------------------------------------------------------
-- Forced Row-Level Security on all user-scoped tables (ADR-0009, ADR-0014)
-- `tayt` and `tayt_admin` carry NOBYPASSRLS, so explicit `TO tayt, tayt_admin`
-- policies allow administrative onboarding writes and `tayt`-owned FK cascades.
-- `tayt_user` fails closed (0 rows) whenever `tayt.current_user_id` is unset.
-- `tayt_admin.pronoun_presets` is a global read-only catalog and intentionally omits per-user RLS.
-- ---------------------------------------------------------------------------

ALTER TABLE tayt_admin.user_onboarding_completions ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.user_onboarding_completions FORCE ROW LEVEL SECURITY;

CREATE POLICY user_onboarding_completions_admin_all
    ON tayt_admin.user_onboarding_completions
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_onboarding_completions_user_select
    ON tayt_admin.user_onboarding_completions
    FOR SELECT
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.user_profile_pronouns ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_profile_pronouns FORCE ROW LEVEL SECURITY;

CREATE POLICY user_profile_pronouns_admin_all
    ON tayt_user.user_profile_pronouns
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_profile_pronouns_user_all
    ON tayt_user.user_profile_pronouns
    FOR ALL
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)
    WITH CHECK (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.user_profile_backgrounds ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_profile_backgrounds FORCE ROW LEVEL SECURITY;

CREATE POLICY user_profile_backgrounds_admin_all
    ON tayt_user.user_profile_backgrounds
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_profile_backgrounds_user_all
    ON tayt_user.user_profile_backgrounds
    FOR ALL
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)
    WITH CHECK (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);
