\set ON_ERROR_STOP 0
grant usage on schema public, auth, storage to authenticated;
grant all on all tables in schema public to authenticated;
grant all on all tables in schema storage to authenticated;
grant execute on all functions in schema public, auth, storage to authenticated;
insert into auth.users values ('aaaaaaaa-0000-0000-0000-000000000001'), ('bbbbbbbb-0000-0000-0000-000000000002'), ('cccccccc-0000-0000-0000-000000000003');
set role authenticated;
-- user A
set request.jwt.claim.sub = 'aaaaaaaa-0000-0000-0000-000000000001';
insert into account(id,name,created_at,updated_at) values ('11111111-0000-0000-0000-000000000001','A cash',1,1);
insert into txn(id,type,account_id,amount,date,created_at,updated_at) values ('21111111-0000-0000-0000-000000000001','EXPENSE','11111111-0000-0000-0000-000000000001',500,1,1,1);
insert into family(id,name,invite_code) values ('f0000000-0000-0000-0000-000000000001','Jha family','CODE1');
-- user B joins family
set request.jwt.claim.sub = 'bbbbbbbb-0000-0000-0000-000000000002';
select 'T1 B joins family' as t, public.join_family('CODE1') is not null as ok;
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
