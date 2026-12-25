## ADDED Requirements

### Requirement: Dual TransactionTemplate runners and RLS session-context isolation in `:database`
The `:database` library module (`DatabaseModuleConfiguration`) SHALL expose dedicated `TransactionTemplate` runners for both pools—an `@AdminDatabase` runner on `adminDataSource` and a `@Primary` RLS runner on `userDataSource` applying transaction-local `set_config('tayt.current_user_id', ?, true)`—plus schema-qualified JDBC repositories for OIDC handshake, **User** provisioning, session lifecycle, and RLS userland reads.

#### Scenario: Admin transaction runner atomically commits or rolls back multi-table User registration on adminDataSource
- **GIVEN** `DatabaseModuleConfiguration` wires the `@AdminDatabase` transaction runner to `adminDataSource` (`tayt_admin`)
- **WHEN** a new-**User** registration operation inserts across `tayt_user.users`, `tayt_user.user_profiles`, `tayt_user.user_emails`, `tayt_user.user_email_verifications`, `tayt_user.user_primary_emails`, `tayt_admin.oauth_identities`, and `tayt_admin.user_sessions` using schema-qualified SQL
- **THEN** all statements execute within a single `adminDataSource` JDBC transaction (independently of `tayt_admin`'s `tayt_admin, public` `search_path`), committing all rows together on success and rolling back every row if any constraint or statement fails

#### Scenario: Userland RLS transaction runner scopes queries to transaction-local current_user_id without pool leakage
- **GIVEN** `DatabaseModuleConfiguration` wires the `@Primary` userland RLS transaction runner to `userDataSource` (`tayt_user`)
- **WHEN** a userland repository reads **User**, **Profile**, and primary email records for a specific `user_id` and subsequently returns the physical JDBC connection to the HikariCP pool
- **THEN** the runner executes `set_config('tayt.current_user_id', ..., true)` (`is_local = true`) inside the transaction boundary so the query returns only that **User**'s records, and any subsequent transaction borrowing the same pooled connection without setting `user_id` observes an empty `tayt.current_user_id` and zero rows
