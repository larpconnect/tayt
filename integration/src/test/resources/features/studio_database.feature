Feature: V5, V6, and V7 Studio, Studio Invite, and Studio Request database schema constraints, privileges, and Row-Level Security
  The pre-launch migration CLI applies V1 through V7 in order, creating normalized 3NF-5NF
  NOT NULL tables for Instance Admins, multi-tenant Studios, Studio magic-link invites,
  cross-table reserved Studio aliases, and dual-visibility Studio approval requests with strict
  UUIDv7, UUIDv4, 32-byte token digest, non-UUID kebab-case alias, multiline text, and ON DELETE
  RESTRICT constraints, revoking direct writes from role tayt_user, enforcing fail-closed forced
  Row-Level Security, and isolating admin-only invite, alias registry, moderator actor, and
  private rejection reason tables from role tayt_user.

  Rule: Pre-launch Flyway migrations apply V1 through V7 and enforce V5, V6, and V7 3NF-5NF constraints

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Flyway schema history records V1 through V7 and V5, V6, and V7 tables have zero nullable or sequential columns
      When the Flyway migration history and V5 and V6 studio table metadata are inspected
      And the twelve V7 studio request and alias reservation table metadata are inspected
      Then Flyway schema history contains successful versioned migrations "1", "2", "3", "4", "5", "6", and "7" in order
      And the four V5 studio and instance admin tables have zero nullable columns and zero sequential columns
      And the five V6 studio invite tables have zero nullable columns, zero sequential columns, and forced admin Row-Level Security
      And the twelve V7 studio request tables have zero nullable columns, zero sequential columns, studios_alias_reserved_fk, and dual-tier forced Row-Level Security

    @tier1
    Scenario: V5 table CHECK constraints enforce UUIDv7, UUIDv4, non-UUID kebab-case aliases, and text normalization
      Given authentication state is clean
      When PostgreSQL V5 studio schema constraints are probed directly as role tayt_admin
      Then valid V5 studio and description rows succeed while invalid UUID versions, timestamps, display names, and descriptions are rejected
      And PostgreSQL rejects leading-digit, malformed, reserved-token, hyphenated UUID, and 32-hex UUID studio aliases

    @tier2
    Scenario: V6 table CHECK, uniqueness, and ON DELETE RESTRICT constraints enforce UUIDv7, 32-byte token_sha256, label, normalized email, expiry, unique studio redemption, and audit history retention
      Given authentication state is clean
      When PostgreSQL V6 studio invite schema constraints are probed directly as role tayt_admin
      Then valid V6 studio invite and child lifecycle rows succeed while invalid UUIDv7, token_sha256, expiry, label, and email constraints are rejected
      And PostgreSQL rejects duplicate studio_invites token_sha256 and duplicate studio_invite_redemptions studio_id rows
      And PostgreSQL rejects deleting referenced studio invite creators, redeemed studios, redeemers, and revokers with ON DELETE RESTRICT SQLSTATE 23001

    @tier1
    Scenario: V7 table CHECK, cross-table alias FK, uniqueness, and ON DELETE RESTRICT constraints enforce UUIDv7, non-UUID aliases, multiline bounds, and audit retention
      Given authentication state is clean
      When PostgreSQL V7 studio request schema constraints are probed directly as role tayt_admin
      Then valid V7 studio request lifecycle rows succeed while invalid UUIDv7, non-UUID alias, display_name, description, request_note, shared_reason, and private_reason constraints are rejected
      And PostgreSQL enforces studios_alias_reserved_fk, open-alias and studio-id uniqueness, and ON DELETE RESTRICT SQLSTATE 23001 across all referenced users, studios, and reserved aliases

  Rule: Database role tayt_user respects V5 DML revocations, fail-closed unset RLS, directory reads, and own-row admin visibility

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Role tayt_user is denied V5 writes, sees zero rows when unset, reads directory studios, and sees own-row admin memberships without recursion
      Given authentication state is clean and V5 RLS fixture users and studios are seeded
      When PostgreSQL V5 privileges and forced Row-Level Security policies are audited as role tayt_user
      Then role tayt_user is denied INSERT, UPDATE, and DELETE across all four V5 studio and instance admin tables
      And role tayt_user sees zero rows across all four V5 tables when tayt.current_user_id is unset
      And role tayt_user fails closed with a UUID syntax error across all four V5 tables when tayt.current_user_id is non-UUID
      And role tayt_user reads all directory studios and descriptions while seeing only own-row instance_admins and studio_admins without policy recursion

  Rule: Database role tayt_user is completely denied access to all five V6 studio invite tables

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier2
    Scenario: Role tayt_user is denied SELECT, INSERT, UPDATE, and DELETE across all five V6 studio invite tables
      Given authentication state is clean and V6 studio invite ACL fixture rows are seeded
      When PostgreSQL V6 studio invite privileges are audited as role tayt_user
      Then role tayt_user is denied SELECT, INSERT, UPDATE, and DELETE across all five V6 studio invite tables with and without tayt.current_user_id set

  Rule: Database role tayt_user reads only own-row requester-visible V7 tables while Tier B moderation and alias tables enforce 42501 permission denied

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Role tayt_user enforces own-row SELECT on the eight requester-readable V7 tables, zero DML writes, and 42501 permission denied on reserved aliases, moderator actors, and private rejection reasons
      Given authentication state is clean and V7 studio request RLS and ACL fixture rows are seeded
      When PostgreSQL V7 privileges and forced Row-Level Security policies are audited as role tayt_user
      Then role tayt_user is denied INSERT, UPDATE, and DELETE across all twelve V7 tables and receives SQLSTATE 42501 permission denied on SELECT for reserved_studio_aliases, approval_actors, rejection_actors, and private_rejection_reasons
      And role tayt_user sees zero rows across all eight requester-readable V7 tables when unset or set to another user, fails closed on non-UUID subjects, and reads own requests and shared_reason when set to the requester
