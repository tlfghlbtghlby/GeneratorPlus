\set ON_ERROR_STOP 0
-- seed as superuser
insert into auth.users(id,email) values
 ('00000000-0000-0000-0000-0000000000a1','ownerA@x'),('00000000-0000-0000-0000-0000000000b1','ownerB@x'),
 ('00000000-0000-0000-0000-0000000000c1','accA1@x'),('00000000-0000-0000-0000-0000000000c2','accA2@x');
insert into profiles(owner_id,owner_name) values ('00000000-0000-0000-0000-0000000000a1','A'),('00000000-0000-0000-0000-0000000000b1','B');
insert into licenses(owner_id) values ('00000000-0000-0000-0000-0000000000a1'),('00000000-0000-0000-0000-0000000000b1');
insert into boards(id,owner_id,name) values
 ('10000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000a1','A-board1'),
 ('10000000-0000-0000-0000-000000000002','00000000-0000-0000-0000-0000000000a1','A-board2'),
 ('10000000-0000-0000-0000-000000000003','00000000-0000-0000-0000-0000000000b1','B-board1');
-- accountants of A: c1 = wallet balance only; c2 = manager but inactive
insert into accountant_links(accountant_id,owner_id,name,perms,active) values
 ('00000000-0000-0000-0000-0000000000c1','00000000-0000-0000-0000-0000000000a1','c1','{"pay":true,"balance":true,"wallet":true}',true),
 ('00000000-0000-0000-0000-0000000000c2','00000000-0000-0000-0000-0000000000a1','c2','{"manager":true}',false);
