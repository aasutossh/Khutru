create schema if not exists auth;
create table auth.users (id uuid primary key);
create or replace function auth.uid() returns uuid language sql stable as $$ select nullif(current_setting('request.jwt.claim.sub', true), '')::uuid $$;
create or replace function auth.jwt() returns jsonb language sql stable as $$ select coalesce(nullif(current_setting('request.jwt.claims', true), ''), '{}')::jsonb $$;
create schema if not exists storage;
create table storage.buckets (id text primary key, name text, public boolean, file_size_limit bigint, allowed_mime_types text[]);
create table storage.objects (id uuid primary key default gen_random_uuid(), bucket_id text, name text, owner_id text);
create or replace function storage.filename(name text) returns text language sql as $$ select (string_to_array(name, '/'))[array_length(string_to_array(name, '/'), 1)] $$;
alter table storage.objects enable row level security;
create or replace function storage.foldername(name text) returns text[] language sql as $$ select (string_to_array(name, '/'))[1:array_length(string_to_array(name,'/'),1)-1] $$;
create role authenticated;
create role anon;
-- Mirror Supabase defaults: API roles get table privileges automatically; schema.sql then narrows them.
grant usage on schema public, auth, storage to authenticated;
-- Simulate "Grant API access to new tables automatically" = OFF: no default privileges.
-- schema.sql must grant everything itself.
grant all on all tables in schema storage to authenticated;
grant execute on all functions in schema auth, storage to authenticated;
