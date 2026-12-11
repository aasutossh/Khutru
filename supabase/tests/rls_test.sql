\set ON_ERROR_STOP 0
insert into auth.users values ('aaaaaaaa-0000-0000-0000-000000000001'), ('bbbbbbbb-0000-0000-0000-000000000002'), ('cccccccc-0000-0000-0000-000000000003');
set role authenticated;
-- user A
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
insert into account(id,name,created_at,updated_at) values ('11111111-0000-0000-0000-000000000001','A cash',1,1);
insert into txn(id,type,account_id,amount,date,created_at,updated_at) values ('21111111-0000-0000-0000-000000000001','EXPENSE','11111111-0000-0000-0000-000000000001',500,1,1,1);
insert into family(id,name,invite_code) values ('f0000000-0000-0000-0000-000000000001','Jha family','c0de1c0de1c0');
-- user B joins family
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
select 'T1 B joins family' as t, public.join_family('c0de1c0de1c0') is not null as ok;
select 'T2 B sees A account before share (expect 0)' as t, count(*) from account;
select 'T3 B sees A txn before share (expect 0)' as t, count(*) from txn;
insert into account(id,name,created_at,updated_at) values ('22222222-0000-0000-0000-000000000002','B wallet',1,1);
-- A shares account as VIEWER with B, tries to share with C (not family)
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
select 'T4 A sees B own account (expect 0)' as t, count(*) from account where id='22222222-0000-0000-0000-000000000002';
insert into account_share(account_id,user_id,role,created_at,updated_at) values ('11111111-0000-0000-0000-000000000001','bbbbbbbb-0000-0000-0000-000000000002','VIEWER',1,1);
\echo T5 share with non-family C should FAIL:
insert into account_share(account_id,user_id,role,created_at,updated_at) values ('11111111-0000-0000-0000-000000000001','cccccccc-0000-0000-0000-000000000003','VIEWER',1,1);
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
select 'T6 B sees shared account (expect 1)' as t, count(*) from account where id='11111111-0000-0000-0000-000000000001';
select 'T7 B sees shared txn (expect 1)' as t, count(*) from txn;
\echo T8 viewer B insert txn should FAIL:
insert into txn(id,type,account_id,amount,date,created_at,updated_at) values ('21111111-0000-0000-0000-000000000009','EXPENSE','11111111-0000-0000-0000-000000000001',100,1,1,1);
\echo T9 B update A account should affect 0 rows:
update account set name='hacked' where id='11111111-0000-0000-0000-000000000001';
-- A upgrades to EDITOR
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
update account_share set role='EDITOR' where user_id='bbbbbbbb-0000-0000-0000-000000000002';
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
\echo T10 editor B insert txn should SUCCEED:
insert into txn(id,type,account_id,amount,date,created_at,updated_at) values ('21111111-0000-0000-0000-000000000010','EXPENSE','11111111-0000-0000-0000-000000000001',100,1,1,1);
-- C sees nothing
set request.jwt.claim.sub = 'cccccccc-0000-0000-0000-000000000003';
select 'T11 C sees accounts (expect 0)' as t, count(*) from account;
select 'T12 C sees txns (expect 0)' as t, count(*) from txn;
\echo T13 C join with bad code should FAIL:
select public.join_family('WRONG');
-- storage
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
\echo T14 editor B upload receipt to shared account should SUCCEED:
insert into storage.objects(bucket_id,name) values ('receipts','11111111-0000-0000-0000-000000000001/21111111-0000-0000-0000-000000000010/x.webp');
set request.jwt.claim.sub = 'cccccccc-0000-0000-0000-000000000003';
\echo T15 C upload receipt to A account should FAIL:
insert into storage.objects(bucket_id,name) values ('receipts','11111111-0000-0000-0000-000000000001/x/y.webp');
select 'T16 C sees receipts (expect 0)' as t, count(*) from storage.objects;
-- ---- security-review regressions ----
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
insert into category(id,name,type,created_at,updated_at) values ('c1111111-0000-0000-0000-000000000001','A food','EXPENSE',1,1);
insert into txn_line(id,txn_id,category_id,amount,created_at,updated_at) values ('31111111-0000-0000-0000-000000000001','21111111-0000-0000-0000-000000000001','c1111111-0000-0000-0000-000000000001',500,1,1);
\echo R1 A transfer into B private wallet should FAIL:
insert into txn(id,type,account_id,to_account_id,amount,date,created_at,updated_at) values ('21111111-0000-0000-0000-000000000020','TRANSFER','11111111-0000-0000-0000-000000000001','22222222-0000-0000-0000-000000000002',100,1,1,1);
\echo R2 owner A adds C to family directly should FAIL:
insert into family_member(family_id,user_id) values ('f0000000-0000-0000-0000-000000000001','cccccccc-0000-0000-0000-000000000003');
set request.jwt.claim.sub = 'cccccccc-0000-0000-0000-000000000003';
insert into account(id,name,created_at,updated_at) values ('33333333-0000-0000-0000-000000000003','C cash',1,1);
insert into category(id,name,type,created_at,updated_at) values ('c3333333-0000-0000-0000-000000000003','C secret','EXPENSE',1,1);
\echo R3 C audit forgery on A account should FAIL:
insert into audit_log(id,entity,entity_id,account_id,at) values (gen_random_uuid(),'txn','21111111-0000-0000-0000-000000000001','11111111-0000-0000-0000-000000000001',1);
select 'R4 C sees A categories (expect 0)' as t, count(*) from category where owner_id <> 'cccccccc-0000-0000-0000-000000000003';
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
select 'R5 editor B sees A categories via share (expect 1)' as t, count(*) from category where owner_id = 'aaaaaaaa-0000-0000-0000-000000000001';
\echo R6 B line on shared txn using C category should FAIL:
insert into txn_line(id,txn_id,category_id,amount,created_at,updated_at) values ('31111111-0000-0000-0000-000000000006','21111111-0000-0000-0000-000000000010','c3333333-0000-0000-0000-000000000003',100,1,1);
\echo R7 B line on shared txn using A category should SUCCEED:
insert into txn_line(id,txn_id,category_id,amount,created_at,updated_at) values ('31111111-0000-0000-0000-000000000007','21111111-0000-0000-0000-000000000010','c1111111-0000-0000-0000-000000000001',100,1,1);
-- downgrade B to viewer, then try deletes
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
update account_share set role='VIEWER' where user_id='bbbbbbbb-0000-0000-0000-000000000002';
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
with d as (delete from txn_line returning 1) select 'R8 viewer B hard-deletes lines (expect 0)' as t, count(*) from d;
with u as (update txn_line set amount = 1 returning 1) select 'R9 viewer B updates lines (expect 0)' as t, count(*) from u;
select 'R10 viewer B still reads lines (expect 2)' as t, count(*) from txn_line;
\echo R11 B direct audit insert even on own account should FAIL (server writes audit):
insert into audit_log(id,entity,entity_id,account_id,at) values (gen_random_uuid(),'account','22222222-0000-0000-0000-000000000002','22222222-0000-0000-0000-000000000002',1);
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
select 'R12 A sees server audit rows for txn+lines (expect >=3)' as t, count(*) from audit_log where entity in ('txn','txn_line') and account_id = '11111111-0000-0000-0000-000000000001';
\echo R13 owner A rewrites member user_id should FAIL:
update family_member set user_id = 'cccccccc-0000-0000-0000-000000000003' where user_id = 'bbbbbbbb-0000-0000-0000-000000000002';
with u as (update family_member set role = 'member' where user_id = 'bbbbbbbb-0000-0000-0000-000000000002' returning 1) select 'R14 owner A changes role (expect 1)' as t, count(*) from u;
set request.jwt.claim.sub = 'cccccccc-0000-0000-0000-000000000003';
select 'R15 C sees A audit (expect 0)' as t, count(*) from audit_log where account_id = '11111111-0000-0000-0000-000000000001';
-- share-audit privacy: D is a second sharee of A's account; D must not see B's share history
reset role;
insert into auth.users values ('dddddddd-0000-0000-0000-000000000004');
set role authenticated;
set request.jwt.claim.sub = 'dddddddd-0000-0000-0000-000000000004';
select 'R16 D joins family' as t, public.join_family('c0de1c0de1c0') is not null as ok;
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
insert into account_share(account_id,user_id,role,created_at,updated_at) values ('11111111-0000-0000-0000-000000000001','dddddddd-0000-0000-0000-000000000004','VIEWER',1,1);
select 'R17 owner A sees all share audit (expect >=2)' as t, count(*) from audit_log where entity = 'account_share';
set request.jwt.claim.sub = 'dddddddd-0000-0000-0000-000000000004';
select 'R18 D sees only own share audit (expect 1)' as t, count(*) from audit_log where entity = 'account_share';
select 'R19 D sees txn audit of shared account (expect >=1)' as t, count(*) from audit_log where entity = 'txn';
-- members without an email (anonymous sign-in): no writes before joining a family, never start a family,
-- only their own "spent by" people, no email addresses
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
insert into person(id,name,created_at,updated_at) values ('66666666-0000-0000-0000-000000000001','Aama',1,1);
reset role;
insert into auth.users values ('eeeeeeee-0000-0000-0000-000000000005');
set role authenticated;
set request.jwt.claim.sub = 'eeeeeeee-0000-0000-0000-000000000005';
set request.jwt.claims = '{"is_anonymous": true}';
\echo N1 anon E outside any family inserts an account should FAIL:
insert into account(id,name,created_at,updated_at) values ('55555555-0000-0000-0000-000000000005','E cash',1,1);
\echo N2 anon E outside any family sets a profile should FAIL:
insert into profile(id,display_name) values ('eeeeeeee-0000-0000-0000-000000000005','Spam');
select 'N3 anon E sees accounts (expect 0)' as t, count(*) from account;
select 'N4 anon E joins family' as t, public.join_family('c0de1c0de1c0') is not null as ok;
insert into account(id,name,created_at,updated_at) values ('55555555-0000-0000-0000-000000000005','E cash',1,1);
select 'N5 anon member E adds own account (expect 1)' as t, count(*) from account where id = '55555555-0000-0000-0000-000000000005';
insert into profile(id,display_name) values ('eeeeeeee-0000-0000-0000-000000000005','Ram');
select 'N6 anon member E sets own name (expect 1)' as t, count(*) from profile where id = 'eeeeeeee-0000-0000-0000-000000000005';
\echo N7 anon member E starts a family should FAIL:
insert into family(name,invite_code) values ('Spam family','0123456789ab');
with u as (update person set name = 'x' where id = '66666666-0000-0000-0000-000000000001' returning 1)
  select 'N8 anon member E renames A person (expect 0)' as t, count(*) from u;
\echo N9 anon member E adds a person owned by A should FAIL:
insert into person(id,owner_id,name,created_at,updated_at) values (gen_random_uuid(),'aaaaaaaa-0000-0000-0000-000000000001','x',1,1);
\echo N10 E reads profile emails should FAIL:
select email from profile;
set request.jwt.claims = '';
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
select 'N11 email member B sees family names (expect 1)' as t, count(display_name) from profile;
\echo N12 short invite code should FAIL:
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
update family set invite_code = 'abc' where id = 'f0000000-0000-0000-0000-000000000001';
-- removing a member replaces the invite code at once, so they cannot come back with it
with d as (delete from family_member where user_id = 'eeeeeeee-0000-0000-0000-000000000005' returning 1)
  select 'N13 owner A removes E (expect 1)' as t, count(*) from d;
select 'N14 old invite code still works (expect 0)' as t, count(*) from family where invite_code = 'c0de1c0de1c0';
set request.jwt.claim.sub = 'eeeeeeee-0000-0000-0000-000000000005';
set request.jwt.claims = '{"is_anonymous": true}';
\echo N15 removed E rejoins with the old code should FAIL:
select public.join_family('c0de1c0de1c0');
set request.jwt.claims = '';
-- the app sends every row as an upsert (insert ... on conflict do update); a brand-new account must pass
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
with u as (insert into account(id,owner_id,name,created_at,updated_at) values ('a0a0a0a0-0000-4000-8000-000000000016','aaaaaaaa-0000-0000-0000-000000000001','Upserted',1,1)
  on conflict (id) do update set name = excluded.name returning 1)
  select 'N16 owner A upserts a new account (expect 1)' as t, count(*) from u;
\echo N17 A upserts a new account owned by B should FAIL:
insert into account(id,owner_id,name,created_at,updated_at) values (gen_random_uuid(),'bbbbbbbb-0000-0000-0000-000000000002','Not mine',1,1)
  on conflict (id) do update set name = excluded.name;
