-- Declarative 3NF-5NF authentication factor persistence for active browser sessions
-- (ADR-0006, ADR-0009, ADR-0015).
-- Executed by NOSUPERUSER NOCREATEROLE database owner `tayt`.
-- Resides exclusively in `tayt_admin` with zero table privileges granted to `tayt_user`.

CREATE TABLE tayt_admin.user_session_factors (
    token_hash BYTEA NOT NULL
        REFERENCES tayt_admin.user_sessions (token_hash) ON DELETE CASCADE,
    factor TEXT NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (token_hash, factor),
    CONSTRAINT user_session_factors_token_hash_len_check
        CHECK (octet_length(token_hash) = 32),
    CONSTRAINT user_session_factors_factor_trimmed_check
        CHECK (factor = btrim(factor) AND length(factor) > 0 AND length(factor) <= 100)
);
