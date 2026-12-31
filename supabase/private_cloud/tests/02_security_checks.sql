\set ON_ERROR_STOP 0
\echo '--- T1 anon reads boards (expect permission denied)'
set role anon; select count(*) from boards; reset role;
\echo '--- T2 ownerA sees only own boards (expect 2)'
set role authenticated; select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-0000000000a1"}',false);
select count(*) from boards;
\echo '--- T3 ownerA inserts a board for ownerB (expect RLS violation)'
insert into boards(owner_id,name) values ('00000000-0000-0000-0000-0000000000b1','evil');
\echo '--- T4 ownerA tries to change own profile / license (expect permission denied)'
update licenses set expires_at = now()+interval '100 years' where owner_id='00000000-0000-0000-0000-0000000000a1';
update profiles set deleted_at=null where owner_id='00000000-0000-0000-0000-0000000000a1';
\echo '--- T5 ownerA grants himself an accountant link (expect permission denied)'
insert into accountant_links(accountant_id,owner_id,name) values ('00000000-0000-0000-0000-0000000000c1','00000000-0000-0000-0000-0000000000a1','x');
\echo '--- T6 ownerA truncate (expect permission denied)'
truncate boards;
reset role;
\echo '--- T7 active accountant c1 (wallet+balance, no board mgmt): sees boards of A only (expect 2), cannot insert board'
set role authenticated; select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-0000000000c1"}',false);
select count(*) from boards;
insert into boards(owner_id,name) values ('00000000-0000-0000-0000-0000000000a1','acc-board');
\echo '--- T8 c1 wallet deposit ok, forged created_by ignored (expect created_by = c1)'
insert into wallet_entries(owner_id,kind,amount,created_by) values ('00000000-0000-0000-0000-0000000000a1','deposit',500,'00000000-0000-0000-0000-0000000000a1');
select created_by from wallet_entries;
\echo '--- T9 c1 invalid kind (expect error)'
insert into wallet_entries(owner_id,kind,amount) values ('00000000-0000-0000-0000-0000000000a1','start',500);
\echo '--- T10 c1 negative amount (expect error)'
insert into wallet_entries(owner_id,kind,amount) values ('00000000-0000-0000-0000-0000000000a1','deposit',-5);
\echo '--- T11 c1 writes into owner B (expect RLS violation)'
insert into wallet_entries(owner_id,kind,amount) values ('00000000-0000-0000-0000-0000000000b1','deposit',5);
\echo '--- T12 c1 changes amount of existing entry (expect error)'
update wallet_entries set amount=1;
\echo '--- T13 c1 reads license/profile of A (expect 1 row each), links of others (expect only own)'
select (select count(*) from licenses) lic,(select count(*) from profiles) prof,(select count(*) from accountant_links) links;
reset role;
\echo '--- T14 inactive accountant c2 (manager, active=false): sees nothing (expect 0)'
set role authenticated; select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-0000000000c2"}',false);
select count(*) from boards; select count(*) from wallet_entries;
reset role;
\echo '--- T15 owner whose license expired sees nothing (expect 0)'
update licenses set expires_at=now()-interval '1 day' where owner_id='00000000-0000-0000-0000-0000000000a1';
set role authenticated; select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-0000000000a1"}',false);
select count(*) from boards;
reset role;
\echo '--- T16 accountant of expired owner sees nothing (expect 0)'
set role authenticated; select set_config('request.jwt.claims','{"sub":"00000000-0000-0000-0000-0000000000c1"}',false);
select count(*) from boards;
reset role;
\echo '--- T17 anon calls subscriber_statement with random token (expect null/empty, no error)'
update licenses set expires_at=now()+interval '30 days';
set role anon; select subscriber_statement('99999999-9999-9999-9999-999999999999'::uuid) is null as nul; reset role;
