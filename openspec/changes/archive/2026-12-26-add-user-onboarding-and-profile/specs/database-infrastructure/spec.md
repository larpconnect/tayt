## MODIFIED Requirements

### Requirement: Dual TransactionTemplate runners and RLS session-context isolation in `:database`
The `:database` module (`DatabaseModuleConfiguration`) SHALL expose `@AdminDatabase` (`adminDataSource`) and `@Primary` (`userDataSource` with transaction-local `set_config('tayt.current_user_id', ?, true)`) `TransactionTemplate` runners alongside schema-qualified JDBC repositories for OIDC handshakes, **User** registration, atomic onboarding completion, sessions, `pronoun_presets` reads, and RLS **Profile** reads/updates.

#### Scenario: Admin transaction runner atomically commits or rolls back multi-table User registration on adminDataSource
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** a new-**User** registration operation inserts across `tayt_user.users`, `tayt_user.user_profiles`, `tayt_user.user_emails`, `tayt_user.user_email_verifications`, `tayt_user.user_primary_emails`, `tayt_admin.oauth_identities`, and `tayt_admin.user_sessions` using schema-qualified SQL
- **THEN** all statements execute within a single `adminDataSource` JDBC transaction (independently of `tayt_admin`'s `tayt_admin, public` `search_path`), committing all rows together on success and rolling back every row if any constraint or statement fails

#### Scenario: Admin transaction runner atomically commits onboarding completion across tayt_user Profile tables and tayt_admin.user_onboarding_completions
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** an onboarding-completion operation updates `tayt_user.user_profiles`, upserts or deletes `tayt_user.user_profile_pronouns` and `tayt_user.user_profile_backgrounds`, and executes `INSERT INTO tayt_admin.user_onboarding_completions ... ON CONFLICT (user_id) DO NOTHING`
- **THEN** all cross-schema statements execute atomically within one `adminDataSource` transaction, rolling back **Profile** mutations if recording `tayt_admin.user_onboarding_completions` fails

#### Scenario: Userland RLS transaction runner scopes queries to transaction-local current_user_id without pool leakage
- **GIVEN** `DatabaseModuleConfiguration` wires the `@Primary` userland RLS transaction runner to `userDataSource` (`tayt_user`)
- **WHEN** a userland repository reads **User**, **Profile** (`display_name`, optional `pronouns`, optional `background`, `updateTime`), primary email, and `tayt_admin.user_onboarding_completions` status or executes a masked **Profile** update for a specific `user_id` and subsequently returns the physical JDBC connection to the HikariCP pool
- **THEN** the runner executes `set_config('tayt.current_user_id', ..., true)` (`is_local = true`) inside the transaction boundary so reads and `1:0..1` upserts/deletes affect only that **User**'s records, and any subsequent transaction borrowing the same pooled connection without setting `user_id` observes an empty `tayt.current_user_id` and zero rows
