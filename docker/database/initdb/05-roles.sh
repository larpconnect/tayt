#!/usr/bin/env sh
set -eu

require_non_blank() {
  var_name="$1"
  var_value="$2"
  case "$var_value" in
    *[![:space:]]*) ;;
    *)
      echo "${var_name} must be set and non-blank" >&2
      exit 1
      ;;
  esac
}

require_non_blank "TAYT_DATABASE_MIGRATION_PASSWORD" "${TAYT_DATABASE_MIGRATION_PASSWORD:-}"
require_non_blank "TAYT_DATABASE_ADMIN_PASSWORD" "${TAYT_DATABASE_ADMIN_PASSWORD:-}"
require_non_blank "TAYT_DATABASE_USER_PASSWORD" "${TAYT_DATABASE_USER_PASSWORD:-}"

psql -v ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" \
  --dbname "$POSTGRES_DB" \
  --set=db_name="$POSTGRES_DB" <<'EOSQL'
\getenv mig_pass TAYT_DATABASE_MIGRATION_PASSWORD
\getenv admin_pass TAYT_DATABASE_ADMIN_PASSWORD
\getenv user_pass TAYT_DATABASE_USER_PASSWORD

CREATE ROLE tayt
  LOGIN
  NOSUPERUSER
  NOCREATEDB
  NOCREATEROLE
  NOREPLICATION
  NOBYPASSRLS
  PASSWORD :'mig_pass';

CREATE ROLE tayt_admin
  LOGIN
  NOSUPERUSER
  NOCREATEDB
  NOCREATEROLE
  NOREPLICATION
  NOBYPASSRLS
  PASSWORD :'admin_pass';

CREATE ROLE tayt_user
  LOGIN
  NOSUPERUSER
  NOCREATEDB
  NOCREATEROLE
  NOREPLICATION
  NOBYPASSRLS
  PASSWORD :'user_pass';

ALTER ROLE tayt SET search_path = tayt, public;
ALTER ROLE tayt_admin SET search_path = tayt_admin, public;
ALTER ROLE tayt_user SET search_path = tayt_user, public;

ALTER DATABASE :"db_name" OWNER TO tayt;
REVOKE ALL ON DATABASE :"db_name" FROM PUBLIC;
GRANT CONNECT ON DATABASE :"db_name" TO tayt, tayt_admin, tayt_user;
EOSQL
