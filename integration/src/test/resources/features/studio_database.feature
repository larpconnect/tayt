Feature: V5 and V6 Studio and Studio Invite database schema constraints, privileges, and Row-Level Security
  The pre-launch migration CLI applies V1 through V6 in order, creating normalized 3NF-5NF
  NOT NULL tables for Instance Admins, multi-tenant Studios, and Studio magic-link invites with
  strict UUIDv7, UUIDv4, 32-byte token digest, non-UUID kebab-case alias, and text constraints,
  revoking direct writes from role tayt_user, enforcing fail-closed forced Row-Level Security, and
  denying role tayt_user all access to V6 admin-only studio invite tables.

  Rule: Pre-launch Flyway migrations apply V1 through V6 and enforce V5 and V6 3NF-5NF constraints

    Background:
      Given the serving stack is running and ready behind the Front Door Proxy

    @tier1
    Scenario: Flyway schema history records V1 through V6 and V5 and V6 tables have zero nullable or sequential columns
      When the Flyway migration history and V5 and V6 studio table metadata are inspected
      Then Flyway schema history contains successful versioned migrations "1", "2", "3", "4", "5", and "6" in order
      And the four V5 studio and instance admin tables have zero nullable columns and zero sequential columns
      And the five V6 studio invite tables have zero nullable columns, zero sequential columns, and forced admin Row-Level Security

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
