-- Declarative 3NF-5NF user identity, OIDC authentication, session, and RLS schema
-- (ADR-0006, ADR-0009, ADR-0011).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- All table references are explicitly schema-qualified across `tayt_user` and `tayt_admin`.

-- ---------------------------------------------------------------------------
-- Userland 3NF-5NF identity, profile, and email tables (`tayt_user`)
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_user.users (
    id UUID PRIMARY KEY,
    public_id UUID NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT users_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7),
    CONSTRAINT users_public_id_uuidv4_check
        CHECK (
            uuid_extract_version(public_id) IS NOT NULL
            AND uuid_extract_version(public_id) = 4
        )
);

CREATE TABLE tayt_user.user_profiles (
    user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    display_name TEXT NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT user_profiles_display_name_not_blank_check
        CHECK (length(btrim(display_name)) > 0)
);

CREATE TABLE tayt_user.user_emails (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    email TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT user_emails_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7),
    CONSTRAINT user_emails_email_normalized_check
        CHECK (email = lower(btrim(email)) AND length(email) > 0),
    CONSTRAINT user_emails_user_id_id_unique UNIQUE (user_id, id)
);

CREATE TABLE tayt_user.user_email_verifications (
    user_email_id UUID PRIMARY KEY REFERENCES tayt_user.user_emails (id) ON DELETE CASCADE,
    verified_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE tayt_user.user_primary_emails (
    user_id UUID PRIMARY KEY,
    user_email_id UUID NOT NULL,
    CONSTRAINT user_primary_emails_owner_fk
        FOREIGN KEY (user_id, user_email_id)
        REFERENCES tayt_user.user_emails (user_id, id)
        ON DELETE CASCADE
);

-- ---------------------------------------------------------------------------
-- Schema-isolated authentication and session tables (`tayt_admin`)
-- Zero table privileges granted to `tayt_user` (inherited from V1 defaults).
-- ---------------------------------------------------------------------------

CREATE TABLE tayt_admin.oauth_providers (
    id UUID PRIMARY KEY,
    provider_key TEXT NOT NULL UNIQUE,
    issuer_uri TEXT NOT NULL UNIQUE,
    display_name TEXT NOT NULL,
    enabled BOOLEAN NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT oauth_providers_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7),
    CONSTRAINT oauth_providers_provider_key_normalized_check
        CHECK (provider_key = lower(btrim(provider_key)) AND length(provider_key) > 0),
    CONSTRAINT oauth_providers_issuer_uri_not_blank_check
        CHECK (length(btrim(issuer_uri)) > 0),
    CONSTRAINT oauth_providers_display_name_not_blank_check
        CHECK (length(btrim(display_name)) > 0)
);

INSERT INTO tayt_admin.oauth_providers (
    id,
    provider_key,
    issuer_uri,
    display_name,
    enabled,
    created_at
) VALUES (
    '01a2aa7f-5000-7000-8000-000000000001'::uuid,
    'google',
    'https://accounts.google.com',
    'Google',
    TRUE,
    TIMESTAMPTZ '2026-12-25T00:00:00Z'
);

CREATE TABLE tayt_admin.oauth_identities (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    provider_id UUID NOT NULL REFERENCES tayt_admin.oauth_providers (id),
    subject TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT oauth_identities_id_uuidv7_check
        CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7),
    CONSTRAINT oauth_identities_subject_not_blank_check
        CHECK (length(btrim(subject)) > 0),
    CONSTRAINT oauth_identities_provider_subject_unique UNIQUE (provider_id, subject)
);

CREATE INDEX idx_oauth_identities_user_id
    ON tayt_admin.oauth_identities (user_id);

CREATE TABLE tayt_admin.oauth_authorization_requests (
    state_hash BYTEA PRIMARY KEY,
    provider_id UUID NOT NULL REFERENCES tayt_admin.oauth_providers (id),
    browser_binding_hash BYTEA NOT NULL,
    nonce TEXT NOT NULL,
    pkce_code_verifier TEXT NOT NULL,
    redirect_uri TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT oauth_authorization_requests_state_hash_len_check
        CHECK (octet_length(state_hash) = 32),
    CONSTRAINT oauth_authorization_requests_browser_binding_hash_len_check
        CHECK (octet_length(browser_binding_hash) = 32),
    CONSTRAINT oauth_authorization_requests_nonce_not_blank_check
        CHECK (length(btrim(nonce)) > 0),
    CONSTRAINT oauth_authorization_requests_pkce_not_blank_check
        CHECK (length(btrim(pkce_code_verifier)) > 0),
    CONSTRAINT oauth_authorization_requests_redirect_uri_not_blank_check
        CHECK (length(btrim(redirect_uri)) > 0),
    CONSTRAINT oauth_authorization_requests_expires_after_created_check
        CHECK (expires_at > created_at)
);

CREATE INDEX idx_oauth_authorization_requests_expires_at
    ON tayt_admin.oauth_authorization_requests (expires_at);

CREATE TABLE tayt_admin.user_sessions (
    token_hash BYTEA PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT user_sessions_token_hash_len_check
        CHECK (octet_length(token_hash) = 32),
    CONSTRAINT user_sessions_expires_after_created_check
        CHECK (expires_at > created_at)
);

CREATE INDEX idx_user_sessions_user_id
    ON tayt_admin.user_sessions (user_id);
CREATE INDEX idx_user_sessions_expires_at
    ON tayt_admin.user_sessions (expires_at);

-- ---------------------------------------------------------------------------
-- Forced Row-Level Security on all `tayt_user` identity tables (ADR-0009)
-- `tayt` and `tayt_admin` carry NOBYPASSRLS, so explicit `TO tayt, tayt_admin`
-- policies allow first-login provisioning and `tayt`-owned cross-schema FK checks.
-- `tayt_user` fails closed (0 rows) whenever `tayt.current_user_id` is unset.
-- ---------------------------------------------------------------------------

ALTER TABLE tayt_user.users ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.users FORCE ROW LEVEL SECURITY;

CREATE POLICY users_admin_all
    ON tayt_user.users
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY users_user_select
    ON tayt_user.users
    FOR SELECT
    TO tayt_user
    USING (id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.user_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_profiles FORCE ROW LEVEL SECURITY;

CREATE POLICY user_profiles_admin_all
    ON tayt_user.user_profiles
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_profiles_user_all
    ON tayt_user.user_profiles
    FOR ALL
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)
    WITH CHECK (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.user_emails ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_emails FORCE ROW LEVEL SECURITY;

CREATE POLICY user_emails_admin_all
    ON tayt_user.user_emails
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_emails_user_select
    ON tayt_user.user_emails
    FOR SELECT
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

ALTER TABLE tayt_user.user_email_verifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_email_verifications FORCE ROW LEVEL SECURITY;

CREATE POLICY user_email_verifications_admin_all
    ON tayt_user.user_email_verifications
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_email_verifications_user_select
    ON tayt_user.user_email_verifications
    FOR SELECT
    TO tayt_user
    USING (
        EXISTS (
            SELECT 1
            FROM tayt_user.user_emails e
            WHERE e.id = user_email_id
              AND e.user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid
        )
    );

ALTER TABLE tayt_user.user_primary_emails ENABLE ROW LEVEL SECURITY;
ALTER TABLE tayt_user.user_primary_emails FORCE ROW LEVEL SECURITY;

CREATE POLICY user_primary_emails_admin_all
    ON tayt_user.user_primary_emails
    FOR ALL
    TO tayt, tayt_admin
    USING (true)
    WITH CHECK (true);

CREATE POLICY user_primary_emails_user_all
    ON tayt_user.user_primary_emails
    FOR ALL
    TO tayt_user
    USING (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid)
    WITH CHECK (user_id = nullif(current_setting('tayt.current_user_id', true), '')::uuid);

-- ---------------------------------------------------------------------------
-- Defense-in-depth table privilege restrictions for `tayt_user`
-- `tayt_user` may only read `users`, `user_emails`, and `user_email_verifications`,
-- preventing in-place email mutation without clearing verification state.
-- `user_profiles` and `user_primary_emails` remain writable for the own user via RLS.
-- `tayt_admin` retains full DML across both `tayt_admin.*` and `tayt_user.*`.
-- ---------------------------------------------------------------------------

REVOKE INSERT, UPDATE, DELETE
    ON tayt_user.users, tayt_user.user_emails, tayt_user.user_email_verifications
    FROM tayt_user;
