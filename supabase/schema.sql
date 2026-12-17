-- Khutru: Supabase schema + row-level security.
-- Run once in your Supabase project: Dashboard → SQL Editor → paste → Run.
-- Safe to re-run (idempotent where possible).
--
-- Access model:
--   * Every user owns their own accounts. Accounts are private by default.
--   * An account becomes visible to another user only through account_share.
--   * Family membership grants NO account access; it is only a directory for inviting/sharing.
--   * Owner-level objects (categories, tags, payees, budgets, rules, templates, recurring) are private to the owner.

create extension if not exists "pgcrypto";

-- ---------- helpers ----------
create or replace function public.touch_updated_at() returns trigger
language plpgsql as $$
begin
  new.updated_at := (extract(epoch from now()) * 1000)::bigint;
  return new;
end $$;

-- ---------- profiles / family ----------
create table if not exists public.profile (
  id uuid primary key references auth.users(id) on delete cascade,
  display_name text not null default '',
  email text,
  updated_at bigint not null default (extract(epoch from now()) * 1000)::bigint
);

create table if not exists public.family (
  id uuid primary key default gen_random_uuid(),
  name text not null,
  owner_id uuid not null references auth.users(id) default auth.uid(),
  invite_code text unique default encode(gen_random_bytes(6), 'hex'),
  updated_at bigint not null default (extract(epoch from now()) * 1000)::bigint
);

create table if not exists public.family_member (
  family_id uuid references public.family(id) on delete cascade,
  user_id uuid references auth.users(id) on delete cascade,
  role text not null default 'member' check (role in ('owner','member')),
  updated_at bigint not null default (extract(epoch from now()) * 1000)::bigint,
  primary key (family_id, user_id)
);

-- ---------- accounts & sharing ----------
create table if not exists public.account (
  id uuid primary key,
  owner_id uuid not null references auth.users(id) default auth.uid(),
  name text not null,
  kind text not null default 'NORMAL',
  subtype text not null default 'CASH',
  icon text, color int,
  currency text not null default 'NPR',
  opening_balance bigint not null default 0,
  locked boolean not null default false,
  archived boolean not null default false,
  exclude_from_reports boolean not null default false,
  sort int not null default 0,
  institution text, account_hint text, notes text,
  credit_limit bigint, statement_day int, due_day int,
  interest_rate_bp int, maturity_date bigint,
  created_at bigint not null, updated_at bigint not null,
  created_by uuid, updated_by uuid,
  deleted boolean not null default false
);

create table if not exists public.account_share (
  account_id uuid references public.account(id) on delete cascade,
  user_id uuid references auth.users(id) on delete cascade,
  role text not null check (role in ('EDITOR','VIEWER')),
  created_at bigint not null, updated_at bigint not null,
  created_by uuid, updated_by uuid,
  deleted boolean not null default false,
  primary key (account_id, user_id)
);

-- Visibility helpers (security definer so policies don't recurse).
-- A share counts only while the owner and the recipient are still in a family together: leaving or being removed
-- ends access to everything shared with you, even if a share row is left behind.
create or replace function public.can_read_account(acc uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from account a where a.id = acc and a.owner_id = auth.uid())
      or exists (select 1 from account_share s join account a on a.id = s.account_id
                 where s.account_id = acc and s.user_id = auth.uid() and not s.deleted
                   and exists (select 1 from family_member me join family_member them using (family_id)
                               where me.user_id = auth.uid() and them.user_id = a.owner_id));
$$;

create or replace function public.can_write_account(acc uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from account a where a.id = acc and a.owner_id = auth.uid())
      or exists (select 1 from account_share s join account a on a.id = s.account_id
                 where s.account_id = acc and s.user_id = auth.uid() and s.role = 'EDITOR' and not s.deleted
                   and exists (select 1 from family_member me join family_member them using (family_id)
                               where me.user_id = auth.uid() and them.user_id = a.owner_id));
$$;

create or replace function public.is_family_peer(other uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from family_member me join family_member them using (family_id)
                 where me.user_id = auth.uid() and them.user_id = other);
$$;

create or replace function public.is_family_member(fid uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from family_member m where m.family_id = fid and m.user_id = auth.uid());
$$;

create or replace function public.is_family_owner(fid uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from family f where f.id = fid and f.owner_id = auth.uid());
$$;

-- The creator of a family automatically becomes its owner-member.
create or replace function public.family_add_owner() returns trigger
language plpgsql security definer set search_path = public as $$
begin
  insert into family_member(family_id, user_id, role) values (new.id, new.owner_id, 'owner')
  on conflict do nothing;
  return new;
end $$;
drop trigger if exists trg_family_owner on public.family;
create trigger trg_family_owner after insert on public.family
  for each row execute function public.family_add_owner();

-- ---------- owner-private reference data ----------
create table if not exists public.category (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  parent_id uuid, name text not null, type text not null,
  icon text, color int, sort int not null default 0, archived boolean not null default false,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.payee (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, default_category_id uuid,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.person (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, sort_order int not null default 0,
  user_id uuid references auth.users(id) on delete set null,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
-- Added after the first release; also applied to existing projects.
alter table public.person add column if not exists user_id uuid references auth.users(id) on delete set null;
create table if not exists public.tag (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, color int,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.budget (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, period text not null, calendar text not null default 'BS',
  start bigint, "end" bigint, amount bigint not null, rollover boolean not null default false,
  account_ids jsonb not null default '[]', category_ids jsonb not null default '[]', tag_ids jsonb not null default '[]',
  archived boolean not null default false,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.budget_limit (
  budget_id uuid references public.budget(id) on delete cascade, category_id uuid,
  owner_id uuid not null default auth.uid(), amount bigint not null,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false,
  primary key (budget_id, category_id)
);
-- Savings goals (app 0.3.8+). account_id: the account whose balance counts as saved; else "saved" is kept by hand.
create table if not exists public.goal (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, target bigint not null, target_date bigint, account_id uuid, saved bigint not null default 0,
  color int, archived boolean not null default false,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.recurring_rule (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, template_json jsonb not null, freq text not null, "interval" int not null default 1,
  anchor_date bigint not null, calendar text not null default 'AD', end_date bigint,
  remind_days_before int not null default 0, generated_through bigint, active boolean not null default true,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.template (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, template_json jsonb not null, sort int not null default 0,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.rule (
  id uuid primary key, owner_id uuid not null default auth.uid(),
  name text not null, priority int not null, enabled boolean not null default true,
  conditions_json jsonb not null, actions_json jsonb not null,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create table if not exists public.fx_rate (
  owner_id uuid not null default auth.uid(),
  date bigint not null, from_ccy text not null, to_ccy text not null, rate numeric not null,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false,
  primary key (owner_id, date, from_ccy, to_ccy)
);

-- ---------- account-scoped data ----------
create table if not exists public.txn (
  id uuid primary key,
  type text not null,
  account_id uuid not null references public.account(id),
  to_account_id uuid references public.account(id),
  amount bigint not null, to_amount bigint,
  date bigint not null,
  title text not null default '', payee_id uuid, note text,
  status text not null default 'POSTED', cleared boolean not null default false,
  recurring_id uuid, loan_id uuid,
  source text not null default 'MANUAL', source_ref text, fx_rate_to_home text,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
-- "Spent by" (a person); added after the first release, so also applied to existing projects.
alter table public.txn add column if not exists spent_by uuid;
-- Which scheduled payment (epoch day) of recurring_id an entry pays.
alter table public.txn add column if not exists occurrence bigint;
alter table public.category add column if not exists default_spent_by uuid;
-- Last agreement with the bank (reconciliation).
alter table public.account add column if not exists reconciled_at bigint;
alter table public.account add column if not exists reconciled_balance bigint;
create index if not exists txn_account_date on public.txn(account_id, date);
create index if not exists txn_updated on public.txn(updated_at);

create table if not exists public.txn_line (
  id uuid primary key,
  txn_id uuid not null references public.txn(id) on delete cascade,
  category_id uuid, amount bigint not null, note text, role text, sort int not null default 0,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);
create index if not exists txn_line_txn on public.txn_line(txn_id);

create table if not exists public.txn_tag (
  txn_id uuid references public.txn(id) on delete cascade, tag_id uuid,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false,
  primary key (txn_id, tag_id)
);

create table if not exists public.attachment (
  id uuid primary key,
  txn_id uuid not null references public.txn(id) on delete cascade,
  remote_path text, bytes bigint not null, width int not null, height int not null,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);

create table if not exists public.loan (
  id uuid primary key,
  account_id uuid not null references public.account(id),
  direction text not null, counterparty text not null, principal bigint not null,
  start_date bigint not null, first_due_date bigint, interest_type text not null,
  annual_rate_bp int not null default 0, compounding text not null default 'MONTHLY',
  tenure_months int, emi_amount bigint, linked_account_id uuid, closed boolean not null default false,
  created_at bigint not null, updated_at bigint not null, created_by uuid, updated_by uuid,
  deleted boolean not null default false
);

create table if not exists public.audit_log (
  id uuid primary key, entity text not null, entity_id uuid not null, account_id uuid,
  user_id uuid not null default auth.uid(), at bigint not null,
  before_json jsonb, after_json jsonb
);

-- ---------- updated_at triggers (server time wins for sync ordering) ----------
do $$
declare t text;
begin
  foreach t in array array['account','account_share','category','payee','person','tag','budget','budget_limit',
    'recurring_rule','template','rule','fx_rate','txn','txn_line','txn_tag','attachment','loan','goal']
  loop
    execute format('drop trigger if exists trg_touch on public.%I', t);
    execute format('create trigger trg_touch before insert or update on public.%I
                    for each row execute function public.touch_updated_at()', t);
  end loop;
end $$;

-- ---------- RLS ----------
alter table public.profile enable row level security;
alter table public.family enable row level security;
alter table public.family_member enable row level security;
alter table public.account enable row level security;
alter table public.account_share enable row level security;
alter table public.category enable row level security;
alter table public.payee enable row level security;
alter table public.person enable row level security;
alter table public.tag enable row level security;
alter table public.budget enable row level security;
alter table public.budget_limit enable row level security;
alter table public.recurring_rule enable row level security;
alter table public.template enable row level security;
alter table public.rule enable row level security;
alter table public.fx_rate enable row level security;
alter table public.txn enable row level security;
alter table public.txn_line enable row level security;
alter table public.txn_tag enable row level security;
alter table public.attachment enable row level security;
alter table public.loan enable row level security;
alter table public.goal enable row level security;
alter table public.audit_log enable row level security;

-- profiles: yourself + family peers (needed to pick whom to share with)
drop policy if exists p_profile_read on public.profile;
create policy p_profile_read on public.profile for select using (id = auth.uid() or public.is_family_peer(id));
drop policy if exists p_profile_write on public.profile;
create policy p_profile_write on public.profile for all using (id = auth.uid()) with check (id = auth.uid());

-- family: members read; owner writes
drop policy if exists p_family_read on public.family;
create policy p_family_read on public.family for select using (owner_id = auth.uid() or public.is_family_member(id));
drop policy if exists p_family_write on public.family;
create policy p_family_write on public.family for all using (owner_id = auth.uid()) with check (owner_id = auth.uid());

drop policy if exists p_fm_read on public.family_member;
create policy p_fm_read on public.family_member for select using (user_id = auth.uid() or public.is_family_peer(user_id));
drop policy if exists p_fm_owner on public.family_member;
-- No INSERT policy: people join only with consent, through join_family(invite code).
-- The owner row is added by the family insert trigger.
-- Owners may change only a member's role, never who the row refers to.
revoke update on public.family_member from authenticated, anon;
grant update (role, updated_at) on public.family_member to authenticated;
drop policy if exists p_fm_owner_update on public.family_member;
create policy p_fm_owner_update on public.family_member for update using (public.is_family_owner(family_id))
  with check (public.is_family_owner(family_id));
-- Owner may remove members; any member may leave.
drop policy if exists p_fm_delete on public.family_member;
create policy p_fm_delete on public.family_member for delete using (public.is_family_owner(family_id) or user_id = auth.uid());

-- Join a family with an invite code (members can't insert themselves directly).
create or replace function public.join_family(code text) returns uuid
language plpgsql security definer set search_path = public as $$
declare fid uuid;
begin
  select id into fid from family where invite_code = code;
  if fid is null then raise exception 'invalid invite code'; end if;
  insert into family_member(family_id, user_id, role) values (fid, auth.uid(), 'member')
  on conflict do nothing;
  return fid;
end $$;

-- accounts
drop policy if exists p_account_read on public.account;
-- owner_id first: an upsert (insert ... on conflict) checks this on the new row before it exists, and
-- can_read_account() looks the row up, so on its own it refused every new account.
create policy p_account_read on public.account for select using (owner_id = auth.uid() or public.can_read_account(id));
drop policy if exists p_account_insert on public.account;
create policy p_account_insert on public.account for insert with check (owner_id = auth.uid());
drop policy if exists p_account_update on public.account;
create policy p_account_update on public.account for update using (owner_id = auth.uid()) with check (owner_id = auth.uid());

-- shares: owner manages; the shared user can see their own share row
drop policy if exists p_share_read on public.account_share;
create policy p_share_read on public.account_share for select using (
  user_id = auth.uid() or exists (select 1 from public.account a where a.id = account_id and a.owner_id = auth.uid()));
drop policy if exists p_share_write on public.account_share;
create policy p_share_write on public.account_share for all using (
  exists (select 1 from public.account a where a.id = account_id and a.owner_id = auth.uid()))
  with check (exists (select 1 from public.account a where a.id = account_id and a.owner_id = auth.uid())
              and public.is_family_peer(user_id));

-- owner-private tables
do $$
declare t text;
begin
  foreach t in array array['category','payee','tag','budget','budget_limit','recurring_rule','template','rule','fx_rate','goal']
  loop
    execute format('drop policy if exists p_owner on public.%I', t);
    execute format('create policy p_owner on public.%I for all using (owner_id = auth.uid()) with check (owner_id = auth.uid())', t);
  end loop;
end $$;

-- People ("spent by") belong to the family: any family member can see, add, rename and link them,
-- so a person added before someone joins can be linked to them later and both phones share it.
drop policy if exists p_owner on public.person;
drop policy if exists p_person_family on public.person;
create policy p_person_family on public.person for all
  using (owner_id = auth.uid() or public.is_family_peer(owner_id))
  with check (owner_id = auth.uid() or public.is_family_peer(owner_id));

-- Entries in a shared account always use the ACCOUNT OWNER's categories.
-- So a reader of a shared account may read exactly the categories owned by that account's owner.
create or replace function public.can_read_category(cat_owner uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select cat_owner = auth.uid()
      or exists (select 1 from account a join account_share s on s.account_id = a.id
                 where a.owner_id = cat_owner and s.user_id = auth.uid() and not s.deleted);
$$;
drop policy if exists p_category_shared_read on public.category;
create policy p_category_shared_read on public.category for select using (public.can_read_category(owner_id));

-- A line's category must belong to the owner of the line's account (blocks pointing at other people's categories).
create or replace function public.category_fits_txn(cat uuid, t_id uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select cat is null or exists (
    select 1 from category c join txn t on t.id = t_id join account a on a.id = t.account_id
    where c.id = cat and c.owner_id = a.owner_id);
$$;

-- Transactions: visible if either side's account is visible.
-- Writing requires editor rights on the source account AND on the destination account of a transfer,
-- so nobody can push entries into an account they cannot edit.
drop policy if exists p_txn_read on public.txn;
create policy p_txn_read on public.txn for select using (
  public.can_read_account(account_id) or (to_account_id is not null and public.can_read_account(to_account_id)));
drop policy if exists p_txn_write on public.txn;
create policy p_txn_write on public.txn for insert with check (
  public.can_write_account(account_id) and (to_account_id is null or public.can_write_account(to_account_id)));
drop policy if exists p_txn_update on public.txn;
create policy p_txn_update on public.txn for update
  using (public.can_write_account(account_id) and (to_account_id is null or public.can_write_account(to_account_id)))
  with check (public.can_write_account(account_id) and (to_account_id is null or public.can_write_account(to_account_id)));

-- Child rows: separate SELECT / INSERT / UPDATE policies. No DELETE policy (soft delete only).
create or replace function public.can_read_txn(t_id uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from txn t where t.id = t_id and (public.can_read_account(t.account_id)
                 or (t.to_account_id is not null and public.can_read_account(t.to_account_id))));
$$;
create or replace function public.can_write_txn(t_id uuid) returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from txn t where t.id = t_id and public.can_write_account(t.account_id)
                 and (t.to_account_id is null or public.can_write_account(t.to_account_id)));
$$;

drop policy if exists p_line_all on public.txn_line;
drop policy if exists p_line_read on public.txn_line;
create policy p_line_read on public.txn_line for select using (public.can_read_txn(txn_id));
drop policy if exists p_line_insert on public.txn_line;
create policy p_line_insert on public.txn_line for insert
  with check (public.can_write_txn(txn_id) and public.category_fits_txn(category_id, txn_id));
drop policy if exists p_line_update on public.txn_line;
create policy p_line_update on public.txn_line for update using (public.can_write_txn(txn_id))
  with check (public.can_write_txn(txn_id) and public.category_fits_txn(category_id, txn_id));

drop policy if exists p_txn_tag_all on public.txn_tag;
drop policy if exists p_txn_tag_read on public.txn_tag;
create policy p_txn_tag_read on public.txn_tag for select using (public.can_read_txn(txn_id));
drop policy if exists p_txn_tag_insert on public.txn_tag;
create policy p_txn_tag_insert on public.txn_tag for insert with check (public.can_write_txn(txn_id));
drop policy if exists p_txn_tag_update on public.txn_tag;
create policy p_txn_tag_update on public.txn_tag for update using (public.can_write_txn(txn_id))
  with check (public.can_write_txn(txn_id));

drop policy if exists p_attach_all on public.attachment;
drop policy if exists p_attach_read on public.attachment;
create policy p_attach_read on public.attachment for select using (public.can_read_txn(txn_id));
drop policy if exists p_attach_insert on public.attachment;
create policy p_attach_insert on public.attachment for insert with check (public.can_write_txn(txn_id));
drop policy if exists p_attach_update on public.attachment;
create policy p_attach_update on public.attachment for update using (public.can_write_txn(txn_id))
  with check (public.can_write_txn(txn_id));

drop policy if exists p_loan_read on public.loan;
create policy p_loan_read on public.loan for select using (public.can_read_account(account_id));
drop policy if exists p_loan_write on public.loan;
create policy p_loan_write on public.loan for insert with check (
  public.can_write_account(account_id) and (linked_account_id is null or public.can_write_account(linked_account_id)));
drop policy if exists p_loan_update on public.loan;
create policy p_loan_update on public.loan for update
  using (public.can_write_account(account_id))
  with check (public.can_write_account(account_id) and (linked_account_id is null or public.can_write_account(linked_account_id)));

drop policy if exists p_audit_read on public.audit_log;
-- Share history is as private as the shares themselves (p_share_read): the account owner, or the shared user.
create policy p_audit_read on public.audit_log for select using (
  user_id = auth.uid()
  or (entity <> 'account_share' and account_id is not null and public.can_read_account(account_id))
  or (entity = 'account_share' and (
        exists (select 1 from public.account a where a.id = account_id and a.owner_id = auth.uid())
        or (after_json->>'user_id')::uuid = auth.uid())));
-- Clients can never write audit rows: they come only from the server-side triggers below.
drop policy if exists p_audit_insert on public.audit_log;
revoke insert, update, delete on public.audit_log from authenticated, anon;

create or replace function public.audit_row() returns trigger
language plpgsql security definer set search_path = public as $$
declare
  j jsonb := to_jsonb(new);   -- jsonb access avoids "record has no field" errors across tables
  acc uuid;
  ent_id uuid;
begin
  ent_id := case when tg_table_name = 'account_share' then (j->>'account_id')::uuid else (j->>'id')::uuid end;
  acc := case tg_table_name
           when 'account' then (j->>'id')::uuid
           when 'txn_line' then (select t.account_id from txn t where t.id = (j->>'txn_id')::uuid)
           else (j->>'account_id')::uuid
         end;
  insert into audit_log(id, entity, entity_id, account_id, user_id, at, before_json, after_json)
  values (gen_random_uuid(), tg_table_name, ent_id, acc, coalesce(auth.uid(), (j->>'updated_by')::uuid),
          (extract(epoch from now()) * 1000)::bigint,
          case when tg_op = 'UPDATE' then to_jsonb(old) end, to_jsonb(new));
  return new;
end $$;

do $$
declare t text;
begin
  foreach t in array array['account','account_share','txn','txn_line','loan']
  loop
    execute format('drop trigger if exists trg_audit on public.%I', t);
    execute format('create trigger trg_audit after insert or update on public.%I
                    for each row execute function public.audit_row()', t);
  end loop;
end $$;

-- ---------- table shapes for the app's sync ----------
-- Supabase no longer serves the API's OpenAPI description to public keys, so the app reads column names and
-- types from here instead. Shapes only: no rows.
create or replace function public.khutru_columns() returns table(table_name text, column_name text, data_type text)
language sql stable security definer set search_path = public as $$
  select c.table_name::text, c.column_name::text, c.data_type::text
  from information_schema.columns c
  join pg_tables p on p.schemaname = 'public' and p.tablename = c.table_name
  where c.table_schema = 'public'
  order by c.table_name, c.ordinal_position;
$$;

-- ---------- members without an email (anonymous sign-in) ----------
-- An invited family member may sign in without an email (Supabase "anonymous sign-ins"). Anyone holding the
-- public key can mint such a session, so: an anonymous user writes nothing until they have joined a family with
-- an invite code, never starts a family, and changes only their own "spent by" people.
create or replace function public.is_anon_user() returns boolean language sql stable as $$
  select coalesce((auth.jwt() ->> 'is_anonymous')::boolean, false);
$$;
create or replace function public.anon_may_write() returns boolean
language sql stable security definer set search_path = public as $$
  select not public.is_anon_user() or exists (select 1 from family_member where user_id = auth.uid());
$$;
do $$
declare t text;
begin
  foreach t in array array['profile','account','account_share','category','payee','person','tag','budget','budget_limit',
                           'recurring_rule','template','rule','fx_rate','txn','txn_line','txn_tag','attachment','loan','goal']
  loop
    execute format('drop policy if exists p_anon_insert on public.%I', t);
    execute format('create policy p_anon_insert on public.%I as restrictive for insert to authenticated with check (public.anon_may_write())', t);
    execute format('drop policy if exists p_anon_update on public.%I', t);
    execute format('create policy p_anon_update on public.%I as restrictive for update to authenticated using (public.anon_may_write())', t);
  end loop;
end $$;
drop policy if exists p_family_no_anon on public.family;
create policy p_family_no_anon on public.family as restrictive for insert to authenticated with check (not public.is_anon_user());
drop policy if exists p_person_anon_insert on public.person;
create policy p_person_anon_insert on public.person as restrictive for insert to authenticated
  with check (not public.is_anon_user() or owner_id = auth.uid());
drop policy if exists p_person_anon_update on public.person;
create policy p_person_anon_update on public.person as restrictive for update to authenticated
  using (not public.is_anon_user() or owner_id = auth.uid());
-- Whoever leaves or is removed knows the invite code: the server replaces it in the same statement, so the old
-- invite stops working even if the app never gets to do it.
create or replace function public.rotate_invite_on_leave() returns trigger
language plpgsql security definer set search_path = public, extensions as $$
begin
  update family set invite_code = encode(gen_random_bytes(6), 'hex')
  where id = old.family_id and owner_id <> old.user_id;
  return old;
end $$;
drop trigger if exists trg_rotate_invite on public.family_member;
create trigger trg_rotate_invite after delete on public.family_member
  for each row execute function public.rotate_invite_on_leave();
-- Invite codes stay long enough that guessing one is hopeless (12 hex characters = 48 bits).
alter table public.family drop constraint if exists family_invite_len;
alter table public.family add constraint family_invite_len check (invite_code is null or length(invite_code) >= 12);

-- ---------- explicit API grants ----------
-- Works whether or not "Grant API access to new tables automatically" is enabled in the project:
-- signed-in users get exactly these privileges (RLS still decides which rows); anonymous gets nothing.
grant usage on schema public to authenticated;
revoke all on all tables in schema public from anon;
revoke all on all functions in schema public from anon, public;

grant select, insert, update on
  public.profile, public.family, public.account, public.account_share,
  public.category, public.payee, public.person, public.tag, public.budget, public.budget_limit,
  public.recurring_rule, public.template, public.rule, public.fx_rate,
  public.txn, public.txn_line, public.txn_tag, public.attachment, public.loan, public.goal
  to authenticated;
grant select, delete on public.family_member to authenticated;
grant update (role, updated_at) on public.family_member to authenticated;
grant select on public.audit_log to authenticated;
revoke delete on
  public.profile, public.family, public.account, public.account_share,
  public.category, public.payee, public.person, public.tag, public.budget, public.budget_limit,
  public.recurring_rule, public.template, public.rule, public.fx_rate,
  public.txn, public.txn_line, public.txn_tag, public.attachment, public.loan, public.goal
  from authenticated;
revoke insert, update, delete on public.audit_log from authenticated;
-- Supabase's default "grant all" also gives TRUNCATE (bypasses RLS), REFERENCES and TRIGGER. Remove them.
revoke truncate, references, trigger on all tables in schema public from authenticated, anon;
revoke insert, update on public.family_member from authenticated;
grant update (role, updated_at) on public.family_member to authenticated;

-- Family members see each other's names, never their email addresses.
revoke select on public.profile from authenticated;
grant select (id, display_name, updated_at) on public.profile to authenticated;

-- Functions callable by signed-in users (RLS helpers are also used inside policies).
grant execute on function
  public.join_family(text), public.can_read_account(uuid), public.can_write_account(uuid),
  public.is_family_peer(uuid), public.is_family_member(uuid), public.is_family_owner(uuid),
  public.can_read_category(uuid), public.category_fits_txn(uuid, uuid),
  public.can_read_txn(uuid), public.can_write_txn(uuid),
  public.is_anon_user(), public.anon_may_write(), public.khutru_columns()
  to authenticated;
-- Lets the app check a project before anyone signs in.
grant execute on function public.khutru_columns() to anon;

-- No DELETE policies anywhere: rows are soft-deleted (deleted = true) so sync can propagate removals.

-- ---------- receipts storage ----------
-- Bucket: receipts (private). Object path: {account_id}/{txn_id}/{attachment_id}.webp
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('receipts', 'receipts', false, 81920, array['image/webp'])
on conflict (id) do update set file_size_limit = 81920, allowed_mime_types = array['image/webp'];

drop policy if exists p_receipts_read on storage.objects;
create policy p_receipts_read on storage.objects for select using (
  bucket_id = 'receipts' and public.can_read_account(((storage.foldername(name))[1])::uuid));
drop policy if exists p_receipts_write on storage.objects;
create policy p_receipts_write on storage.objects for insert with check (
  bucket_id = 'receipts' and public.can_write_account(((storage.foldername(name))[1])::uuid));
-- Uploads use x-upsert, so a retried upload replaces the object: only by the user who uploaded it.
-- Anonymous users upload receipts only once they are in a family (see "members without an email").
drop policy if exists p_receipts_anon on storage.objects;
create policy p_receipts_anon on storage.objects as restrictive for insert to authenticated with check (
  bucket_id <> 'receipts' or public.anon_may_write());
drop policy if exists p_receipts_update on storage.objects;
create policy p_receipts_update on storage.objects for update using (
  bucket_id = 'receipts' and owner_id = (select auth.uid())::text
  and public.can_write_account(((storage.foldername(name))[1])::uuid));
-- A receipt image can be deleted only after its attachment row is marked removed (so the removal is recorded).
drop policy if exists p_receipts_delete on storage.objects;
create policy p_receipts_delete on storage.objects for delete using (
  bucket_id = 'receipts' and public.can_write_account(((storage.foldername(name))[1])::uuid)
  and exists (select 1 from public.attachment at
              where at.deleted and at.txn_id::text = (storage.foldername(name))[2]
                and at.id::text || '.webp' = storage.filename(name)));

-- ---------- family invites ----------
-- Someone in a family invites a person: a one-time ticket, tied to the person's email when one is given. The link
-- (QR code or message) carries the ticket; the person signs in (Google or an emailed code, both prove the email)
-- and accept_invite puts them in the family. A used ticket works only for whoever used it, so tapping the old link
-- on a new phone still signs them back in. Only the ticket's hash is stored. The links open the app through
-- supabase/functions/join: deploy it with
--   supabase functions deploy join --no-verify-jwt
drop function if exists public.create_member_login(uuid, text, text);
drop function if exists public.create_member_login(uuid, text, text, text);
create table if not exists public.family_invite (
  token_hash text primary key,
  family_id uuid not null references public.family(id) on delete cascade,
  email text,
  name text not null default '',
  -- The inviter's person row to link once accepted (see take_invite_links).
  person_id uuid,
  created_by uuid not null default auth.uid() references auth.users(id) on delete cascade,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default now() + interval '30 days',
  used_by uuid references auth.users(id) on delete cascade,
  used_at timestamptz
);
alter table public.family_invite enable row level security;
-- No policies and no grants: only the functions below touch it.
revoke all on public.family_invite from public, anon, authenticated;

create or replace function public.create_invite(fid uuid, member_name text, member_email text, person uuid) returns text
language plpgsql security definer set search_path = public, extensions as $$
declare tok text := encode(gen_random_bytes(24), 'hex'); addr text := lower(trim(coalesce(member_email, '')));
begin
  if auth.uid() is null or public.is_anon_user() or not public.is_family_member(fid) then raise exception 'not allowed'; end if;
  if addr <> '' and addr !~ '^[^@\s]+@[^@\s]+\.[^@\s]+$' then raise exception 'invalid email'; end if;
  insert into family_invite (token_hash, family_id, email, name, person_id)
  values (encode(digest(tok, 'sha256'), 'hex'), fid, nullif(addr, ''), left(trim(coalesce(member_name, '')), 40), person);
  return tok;
end $$;

-- Puts the signed-in person in the invite's family. An invite with an email needs a sign-in that proved it (Google
-- or an emailed code); one without takes anyone, a guest too. Returns {family_id, family}.
create or replace function public.accept_invite(tok text) returns jsonb
language plpgsql security definer set search_path = public, extensions as $$
declare inv family_invite; me uuid := auth.uid();
begin
  if me is null then raise exception 'not allowed'; end if;
  select * into inv from family_invite where token_hash = encode(digest(coalesce(tok, ''), 'sha256'), 'hex') for update;
  if inv.token_hash is null then raise exception 'invalid invite'; end if;
  if inv.used_by is not null and inv.used_by <> me then raise exception 'invite already used'; end if;
  if inv.used_by is null then
    if inv.expires_at < now() then raise exception 'invite expired'; end if;
    -- Someone who left the family can't bring people in with links made before.
    if not exists (select 1 from family_member where family_id = inv.family_id and user_id = inv.created_by) then
      raise exception 'invalid invite';
    end if;
    -- Already in (the inviter checking their own link, say): the ticket stays for the person it was made for.
    if exists (select 1 from family_member where family_id = inv.family_id and user_id = me) then
      raise exception 'already in this family';
    end if;
    -- The email must be one the sign-in proved (Google, or a confirmed code), not just claimed.
    if inv.email is not null and not exists (select 1 from auth.users u where u.id = me and u.email_confirmed_at is not null
                                              and lower(u.email) = inv.email and not coalesce(u.is_anonymous, false)) then
      raise exception 'invite is for another email';
    end if;
    update family_invite set used_by = me, used_at = now() where token_hash = inv.token_hash;
    insert into family_member (family_id, user_id, role) values (inv.family_id, me, 'member') on conflict do nothing;
    if inv.name <> '' then
      insert into profile (id, display_name) values (me, inv.name)
        on conflict (id) do update set display_name = coalesce(nullif(profile.display_name, ''), excluded.display_name);
    end if;
  elsif not exists (select 1 from family_member where family_id = inv.family_id and user_id = me) then
    -- Used by this person, who left or was removed since: the old link does not bring them back.
    raise exception 'invite already used';
  end if;
  return jsonb_build_object('family_id', inv.family_id, 'family', (select name from family where id = inv.family_id));
end $$;

-- The inviter's phone links its people to the accounts that accepted their invites, then acknowledges each one it
-- linked (a person row not on that phone yet stays for next time).
drop function if exists public.take_invite_links();
create or replace function public.invite_links() returns table (token_hash text, person_id uuid, user_id uuid)
language sql stable security definer set search_path = public as $$
  select fi.token_hash, fi.person_id, fi.used_by from family_invite fi
  where fi.created_by = auth.uid() and fi.used_by is not null and fi.person_id is not null;
$$;
create or replace function public.ack_invite_links(hashes text[]) returns void
language sql security definer set search_path = public as $$
  update family_invite set person_id = null where created_by = auth.uid() and token_hash = any(hashes);
$$;

-- Settings the app reads before anyone signs in: the Google sign-in client (a Web client ID from Google Cloud;
-- blank turns the Google button off). Set it with
--   insert into public.app_config values ('google_client_id', '<id>.apps.googleusercontent.com')
--   on conflict (key) do update set value = excluded.value;
create table if not exists public.app_config (key text primary key, value text not null);
alter table public.app_config enable row level security;
revoke all on public.app_config from public, anon, authenticated;
create or replace function public.khutru_config() returns jsonb
language sql stable security definer set search_path = public as $$
  select coalesce(jsonb_object_agg(key, value) filter (where key in ('google_client_id')), '{}'::jsonb) from app_config;
$$;

revoke execute on function public.create_invite(uuid, text, text, uuid), public.accept_invite(text),
  public.invite_links(), public.ack_invite_links(text[]), public.khutru_config() from public, anon;
grant execute on function public.create_invite(uuid, text, text, uuid), public.accept_invite(text),
  public.invite_links(), public.ack_invite_links(text[]), public.khutru_config() to authenticated;
grant execute on function public.khutru_config() to anon;
