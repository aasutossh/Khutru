#!/usr/bin/env bash
# Runs schema.sql (twice, to prove it is re-runnable) and the RLS privacy tests
# against a throwaway Postgres 17 container. Requires Docker.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
name=khutru-pg-test
docker run -d --rm --name "$name" -e POSTGRES_HOST_AUTH_METHOD=trust postgres:17 >/dev/null
trap 'docker stop "$name" >/dev/null' EXIT
# The image's init phase runs a socket-only temporary server; wait for the real one on TCP.
until docker exec "$name" pg_isready -h 127.0.0.1 -U postgres -q 2>/dev/null; do :; done
docker cp "$here/supabase_stubs.sql" "$name:/stubs.sql"
docker cp "$here/../schema.sql" "$name:/schema.sql"
docker cp "$here/rls_test.sql" "$name:/rls_test.sql"
docker exec "$name" psql -U postgres -v ON_ERROR_STOP=1 -q -f /stubs.sql
docker exec "$name" psql -U postgres -v ON_ERROR_STOP=1 -q -f /schema.sql 2>/dev/null
docker exec "$name" psql -U postgres -v ON_ERROR_STOP=1 -q -f /schema.sql 2>/dev/null
docker exec "$name" psql -U postgres -q -f /rls_test.sql 2>&1 | grep -E '^ [TRN][0-9]|^[TRN][0-9]|ERROR'
