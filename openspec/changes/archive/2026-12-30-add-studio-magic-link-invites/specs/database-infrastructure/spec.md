## MODIFIED Requirements

### Requirement: Dual TransactionTemplate runners and RLS session-context isolation in `:database`
The `:database` module (`DatabaseModuleConfiguration`) SHALL remain free of `org.springframework.security..` and expose `@AdminDatabase` and `@Primary` (`set_config('tayt.current_user_id', ?, true)`) `TransactionTemplate` runners alongside schema-qualified JDBC repositories for OIDC handshakes, **User** registration/onboarding, sessions and `user_session_factors`, `instance_admins`, `pronoun_presets`, RLS **Profile** operations, **Studio** invites, and **Studio** creation/queries.

#### Scenario: Admin transaction runner atomically commits or rolls back multi-table User registration on adminDataSource
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** a new-**User** registration operation inserts across `tayt_user.users`, `tayt_user.user_profiles`, `tayt_user.user_emails`, `tayt_user.user_email_verifications`, `tayt_user.user_primary_emails`, `tayt_admin.oauth_identities`, `tayt_admin.user_sessions`, and `tayt_admin.user_session_factors` using schema-qualified SQL
- **THEN** all statements execute within a single `adminDataSource` JDBC transaction (independently of `tayt_admin`'s `tayt_admin, public` `search_path`), committing all rows together on success and rolling back every row if any constraint or statement fails

#### Scenario: Active session lookup resolves User identifiers and persisted factor grants on adminDataSource
- **GIVEN** an unexpired session `token_hash` exists in `tayt_admin.user_sessions` linked to `tayt_user.users (id, public_id)` and one or more rows in `tayt_admin.user_session_factors`
- **WHEN** the `@AdminDatabase` auth repository queries the active session by `token_hash` and current UTC timestamp
- **THEN** `:database` returns the internal UUIDv7 `UserId`, external UUIDv4 `PublicUserId`, session lifecycle timestamps, and immutable list of persisted `(factor, issued_at)` records without importing `org.springframework.security..`, and returns empty when the session is missing or expired

#### Scenario: Admin transaction runner atomically commits onboarding completion across tayt_user Profile tables and tayt_admin.user_onboarding_completions
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** an onboarding-completion operation updates `tayt_user.user_profiles`, upserts or deletes `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds`, and executes `INSERT INTO tayt_admin.user_onboarding_completions ... ON CONFLICT (user_id) DO NOTHING`
- **THEN** all cross-schema statements execute atomically within one `adminDataSource` transaction, rolling back **Profile** mutations if recording `tayt_admin.user_onboarding_completions` fails

#### Scenario: Admin transaction runner reconciles Instance Admins and serializes Studio creation quota checks via SELECT FOR NO KEY UPDATE
- **GIVEN** `DatabaseModuleConfiguration` wires `InstanceAdminRepository`, `StudioInviteRepository`, and `StudioRepository` to the `@AdminDatabase` transaction runner on `adminDataSource` (`tayt_admin`)
- **WHEN** `InstanceAdminRepository` reconciles verified emails into `tayt_admin.instance_admins` (`ON CONFLICT (user_id) DO NOTHING`), `StudioInviteRepository` mints/lists/revokes/inspects `tayt_admin.studio_invites`, or `StudioRepository` creates a **Studio** by locking `SELECT id FROM tayt_user.users WHERE id = ? FOR NO KEY UPDATE` (and, when redeeming an invite, locking `SELECT ... FROM tayt_admin.studio_invites WHERE token_sha256 = ? FOR NO KEY UPDATE` to verify unrevoked, unredeemed, unexpired, and optional `restrictedEmail` state) before inserting across `tayt_user.studios`, optional `tayt_user.studio_descriptions`, `tayt_user.studio_admins`, and optional `tayt_admin.studio_invite_redemptions`
- **THEN** all statements execute atomically in a single `adminDataSource` transaction, serializing concurrent self-serve quota checks and single-use invite redemptions while remaining compatible with PostgreSQL `FOR KEY SHARE` foreign-key checks and rolling back every **Studio** and redemption row if any check, duplicate-**Alias** constraint, or child insert fails

#### Scenario: Userland RLS transaction runner scopes queries to transaction-local current_user_id without pool leakage
- **GIVEN** `DatabaseModuleConfiguration` wires the `@Primary` userland RLS transaction runner to `userDataSource` (`tayt_user`)
- **WHEN** a userland repository reads **User**, **Profile** (`display_name`, optional `pronouns`, optional `background`, `updateTime`), primary email, `tayt_admin.user_onboarding_completions` status, own-row `tayt_admin.instance_admins` status, own-row `tayt_user.studio_admins` count, or paginated/single `tayt_user.studios` projections (by UUIDv4 `public_id` or **Alias**), or executes a masked **Profile** update for a specific `user_id` and subsequently returns the physical JDBC connection to the HikariCP pool
- **THEN** the runner executes `set_config('tayt.current_user_id', ..., true)` (`is_local = true`) inside the transaction boundary so user-scoped reads and `1:0..1` **Profile** upserts/deletes affect only that **User**'s allowed rows, and any subsequent transaction borrowing the same pooled connection without setting `user_id` observes an empty `tayt.current_user_id` and zero rows
