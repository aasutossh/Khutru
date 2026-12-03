#!/usr/bin/env python3
"""Apply supabase/schema.sql to your Supabase project and verify it.

Reads the Session-pooler connection URI from private/supabase-db.url (git-ignored),
so the password never appears on a command line, in shell history or in process listings.
Connects over IPv4 only.

Usage:  python3 scripts/supabase_apply.py [--verify-only]
"""
import os
import socket
import subprocess
import sys
from pathlib import Path
from urllib.parse import unquote, urlparse

ROOT = Path(__file__).resolve().parent.parent
URL_FILE = ROOT / "private" / "supabase-db.url"
SCHEMA = ROOT / "supabase" / "schema.sql"

VERIFY_SQL = r"""
select 'tables' as what, count(*)::text as n from information_schema.tables
  where table_schema = 'public' and table_type = 'BASE TABLE'
union all
select 'tables without RLS', coalesce(string_agg(c.relname, ', '), 'none') from pg_class c
  join pg_namespace n on n.oid = c.relnamespace
  where n.nspname = 'public' and c.relkind = 'r' and not c.relrowsecurity
union all
select 'policies (public)', count(*)::text from pg_policies where schemaname = 'public'
union all
select 'policies (storage)', count(*)::text from pg_policies where schemaname = 'storage' and policyname like 'p_receipts%'
union all
select 'receipts bucket', coalesce((select 'ok, limit ' || file_size_limit || ' bytes' from storage.buckets where id = 'receipts'), 'MISSING')
union all
select 'anon table grants', count(*)::text from information_schema.role_table_grants
  where grantee = 'anon' and table_schema = 'public'
union all
select 'risky grants to signed-in users', coalesce(string_agg(distinct privilege_type, ', '), 'none')
  from information_schema.role_table_grants
  where grantee = 'authenticated' and table_schema = 'public'
    and (privilege_type in ('TRUNCATE','REFERENCES','TRIGGER')
         or (privilege_type = 'DELETE' and table_name <> 'family_member'));
"""


def main() -> int:
    if not URL_FILE.exists():
        print(f"Missing {URL_FILE}. Save your Session pooler URI there first (see docs/supabase-setup.md).")
        return 1
    raw = URL_FILE.read_text().strip()
    u = urlparse(raw)
    if u.scheme not in ("postgresql", "postgres") or not u.hostname or not u.password:
        print("The file does not look like a postgresql:// URI with a password.")
        return 1
    if "[YOUR-PASSWORD]" in raw:
        print("Replace [YOUR-PASSWORD] in the URI with your real database password.")
        return 1

    try:
        ipv4 = socket.getaddrinfo(u.hostname, u.port or 5432, socket.AF_INET, socket.SOCK_STREAM)[0][4][0]
    except socket.gaierror:
        print(f"{u.hostname} has no IPv4 address. Use the 'Session pooler' URI, not 'Direct connection'.")
        return 1

    env = dict(os.environ)
    env.update({
        "PGHOST": u.hostname,          # kept for TLS/SNI and the pooler's tenant routing
        "PGHOSTADDR": ipv4,            # forces IPv4
        "PGPORT": str(u.port or 5432),
        "PGUSER": unquote(u.username or "postgres"),
        "PGPASSWORD": unquote(u.password),
        "PGDATABASE": (u.path or "/postgres").lstrip("/") or "postgres",
        "PGSSLMODE": "require",
        "PGCONNECT_TIMEOUT": "15",
    })
    print(f"Connecting to {u.hostname} via IPv4 {ipv4} as {env['PGUSER']} ...")

    if "--verify-only" not in sys.argv:
        r = subprocess.run(["psql", "-v", "ON_ERROR_STOP=1", "-q", "-f", str(SCHEMA)], env=env,
                           capture_output=True, text=True)
        errors = [l for l in r.stderr.splitlines() if "NOTICE" not in l and l.strip()]
        if r.returncode != 0:
            print("schema.sql FAILED:")
            print("\n".join(errors[-20:]))
            return r.returncode
        print("schema.sql applied.")

    r = subprocess.run(["psql", "-X", "-A", "-F", " : ", "-t", "-c", VERIFY_SQL], env=env,
                       capture_output=True, text=True)
    if r.returncode != 0:
        print(r.stderr.strip())
        return r.returncode
    print(r.stdout.strip())
    return 0


if __name__ == "__main__":
    sys.exit(main())
