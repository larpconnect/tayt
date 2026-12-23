#!/usr/bin/env sh
set -eu

/opt/tayt/migration/bin/migration
unset \
  TAYT_DATABASE_MIGRATION_PASSWORD \
  TAYT_DATABASE_MIGRATION_USERNAME \
  TAYT_DATABASE_MIGRATION_CONNECT_RETRIES \
  TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS
exec /opt/tayt/server/bin/server "$@"
