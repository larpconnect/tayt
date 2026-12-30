-- Declarative 3NF-5NF Studio magic-link invite and 1:0..1 lifecycle audit tables
-- (ADR-0006, ADR-0009, ADR-0011, ADR-0017, ADR-0018).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- Resides exclusively in `tayt_admin` with zero table privileges granted to `tayt_user`.

-- ---------------------------------------------------------------------------
-- Platform-administered 3NF-5NF Studio magic-link invites (`tayt_admin`)
-- Zero sequential columns and zero nullable columns; all five tables retain
-- permanent audit history and inherit zero table privileges for `tayt_user`
-- via V1 default privileges while `tayt_admin` retains full DML access.
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.studio_invites (
    id UUID PRIMARY KEY,
    token_sha256 BYTEA NOT NULL UNIQUE,
    created_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT studio_invites_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7),
    CONSTRAINT studio_invites_token_sha256_len_check
        CHECK (octet_length(token_sha256) = 32),
    CONSTRAINT studio_invites_expires_after_created_check
        CHECK (expires_at > created_at)
);

CREATE INDEX idx_studio_invites_created_at_id
    ON tayt_admin.studio_invites (created_at DESC, id DESC);

CREATE TABLE tayt_admin.studio_invite_email_restrictions (
    invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE,
    email TEXT NOT NULL,
    CONSTRAINT studio_invite_email_restrictions_email_check
        CHECK (
            email = lower(btrim(email))
            AND length(email) BETWEEN 3 AND 320
            AND position('@' in email) > 1
            AND email !~ '[[:space:]\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_admin.studio_invite_labels (
    invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE,
    label TEXT NOT NULL,
    CONSTRAINT studio_invite_labels_label_check
        CHECK (
            label = btrim(label)
            AND length(label) BETWEEN 1 AND 255
            AND label !~ '[\u0000-\u001F\u007F-\u009F\u061C\u200E-\u200F\u2028-\u202E\u2066-\u2069]'
        )
);

CREATE TABLE tayt_admin.studio_invite_redemptions (
    invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE,
    studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT,
    redeemed_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT,
    redeemed_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE tayt_admin.studio_invite_revocations (
    invite_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_invites (id) ON DELETE CASCADE,
    revoked_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT,
    revoked_at TIMESTAMPTZ NOT NULL
);

-- ---------------------------------------------------------------------------
-- Forced Row-Level Security on all five tables (ADR-0009, ADR-0018)
-- `tayt` and `tayt_admin` carry NOBYPASSRLS, so explicit `TO tayt, tayt_admin`
-- policies preserve administrative invite lifecycle operations and `tayt`-owned
-- FK checks and `invite_id` cascades. Zero `GRANT` statements and zero
-- `tayt_user` policies exist.
-- ---------------------------------------------------------------------------

ALTER TABLE tayt_admin.studio_invites ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_invites FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_invites_admin_all
    ON tayt_admin.studio_invites
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_invite_email_restrictions ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_invite_email_restrictions FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_invite_email_restrictions_admin_all
    ON tayt_admin.studio_invite_email_restrictions
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_invite_labels ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_invite_labels FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_invite_labels_admin_all
    ON tayt_admin.studio_invite_labels
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_invite_redemptions ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_invite_redemptions FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_invite_redemptions_admin_all
    ON tayt_admin.studio_invite_redemptions
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

ALTER TABLE tayt_admin.studio_invite_revocations ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_admin.studio_invite_revocations FORCE ROW LEVEL SECURITY;

CREATE POLICY studio_invite_revocations_admin_all
    ON tayt_admin.studio_invite_revocations
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);
