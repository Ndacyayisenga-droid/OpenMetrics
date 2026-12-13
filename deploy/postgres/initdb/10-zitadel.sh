#!/bin/sh
# Creates Zitadel's own role and database next to the application database. Runs only when the
# data volume is initialised for the first time (docker-entrypoint-initdb.d).
set -eu

psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v zitadel_user="$ZITADEL_DB_USER" -v zitadel_password="$ZITADEL_DB_PASSWORD" <<'SQL'
CREATE ROLE :"zitadel_user" WITH LOGIN PASSWORD :'zitadel_password';
CREATE DATABASE zitadel OWNER :"zitadel_user";
SQL
