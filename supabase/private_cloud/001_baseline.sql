-- Private cloud schema v1 for one generator owner. Generated from the live central schema.
-- Same user ids as the central cloud (technical users are created with identical uuids).

create table public.profiles (owner_id uuid default auth.uid() not null, owner_name text default ''::text not null, phone text default ''::text not null, generator_name text default ''::text not null, governorate text default ''::text not null, area text default ''::text not null, whatsapp_template text default ''::text not null, receipt_settings jsonb default '{}'::jsonb not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, purge_at timestamp with time zone, deleted_by_owner boolean default false not null);
create table public.licenses (owner_id uuid not null, plan text default 'trial'::text not null, starts_at timestamp with time zone default now() not null, expires_at timestamp with time zone default (now() + '30 days'::interval) not null, active boolean default true not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null);
create table public.accountant_links (accountant_id uuid not null, owner_id uuid not null, name text not null, active boolean default true not null, created_at timestamp with time zone default now() not null, perms jsonb default '{"wa": true, "pay": true, "stats": false, "phones": true, "wallet": true}'::jsonb not null, phone text default ''::text not null, has_password boolean default false not null);
create table public.accountants (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, name text not null, phone text default ''::text not null, permissions jsonb default '{}'::jsonb not null, active boolean default true not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone);
create table public.activity_log (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, action text not null, entity text default ''::text not null, entity_id uuid, details jsonb default '{}'::jsonb not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null);
create table public.amp_prices (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, sub_type_id uuid not null, month date not null, price numeric(14,2) not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, edited_at timestamp with time zone);
create table public.boards (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, name text not null, notes text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, edited_at timestamp with time zone);
create table public.debts (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, subscriber_id uuid not null, amount numeric(14,2) not null, month date not null, note text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone);
create table public.fuses (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, board_id uuid not null, name text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, edited_at timestamp with time zone);
create table public.manual_debts (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, subscriber_id uuid not null, amount numeric not null, due_date date not null, note text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, edited_at timestamp with time zone);
create table public.ops_entries (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, kind text not null, value numeric not null, note text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone);
create table public.payments (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, subscriber_id uuid not null, amount numeric(14,2) not null, month date not null, note text default ''::text not null, paid_at timestamp with time zone default now() not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, created_by uuid default auth.uid());
create table public.purge_log (owner_id uuid not null, tbl text not null, row_id uuid not null, purged_at timestamp with time zone default now() not null);
create table public.resources (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, kind text not null, amount numeric(14,2) not null, month date not null, note text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone);
create table public.sub_types (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, name text not null, amp_price numeric(14,2) default 0 not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, edited_at timestamp with time zone);
create table public.subscribers (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, serial integer, name text not null, phone text default ''::text not null, address text default ''::text not null, amps numeric(10,2) default 0 not null, sub_type_id uuid, board_id uuid, active boolean default true not null, notes text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, public_token uuid default gen_random_uuid() not null, fuse_id uuid, fixed_amount bigint default 0 not null, gift_amps integer default 0 not null, is_free boolean default false not null, house_number text default ''::text not null, edited_at timestamp with time zone);
create table public.wallet_entries (id uuid default gen_random_uuid() not null, owner_id uuid default auth.uid() not null, kind text not null, amount numeric(14,2) not null, note text default ''::text not null, created_at timestamp with time zone default now() not null, updated_at timestamp with time zone default clock_timestamp() not null, deleted_at timestamp with time zone, type text default ''::text not null, with_acc text default ''::text not null, created_by uuid);
alter table public.accountant_links add constraint accountant_links_pkey PRIMARY KEY (accountant_id);
alter table public.accountants add constraint accountants_pkey PRIMARY KEY (id);
alter table public.activity_log add constraint activity_log_pkey PRIMARY KEY (id);
alter table public.amp_prices add constraint amp_prices_pkey PRIMARY KEY (id);
alter table public.boards add constraint boards_pkey PRIMARY KEY (id);
alter table public.debts add constraint debts_pkey PRIMARY KEY (id);
alter table public.fuses add constraint fuses_pkey PRIMARY KEY (id);
alter table public.licenses add constraint licenses_pkey PRIMARY KEY (owner_id);
alter table public.manual_debts add constraint manual_debts_pkey PRIMARY KEY (id);
alter table public.ops_entries add constraint ops_entries_pkey PRIMARY KEY (id);
alter table public.payments add constraint payments_pkey PRIMARY KEY (id);
alter table public.profiles add constraint profiles_pkey PRIMARY KEY (owner_id);
alter table public.purge_log add constraint purge_log_pkey PRIMARY KEY (owner_id, tbl, row_id);
alter table public.resources add constraint resources_pkey PRIMARY KEY (id);
alter table public.sub_types add constraint sub_types_pkey PRIMARY KEY (id);
alter table public.subscribers add constraint subscribers_pkey PRIMARY KEY (id);
alter table public.wallet_entries add constraint wallet_entries_pkey PRIMARY KEY (id);
alter table public.accountants add constraint accountants_owner_id_id_key UNIQUE (owner_id, id);
alter table public.amp_prices add constraint amp_prices_owner_id_id_key UNIQUE (owner_id, id);
alter table public.boards add constraint boards_owner_id_id_key UNIQUE (owner_id, id);
alter table public.debts add constraint debts_owner_id_id_key UNIQUE (owner_id, id);
alter table public.payments add constraint payments_owner_id_id_key UNIQUE (owner_id, id);
alter table public.resources add constraint resources_owner_id_id_key UNIQUE (owner_id, id);
alter table public.sub_types add constraint sub_types_owner_id_id_key UNIQUE (owner_id, id);
alter table public.subscribers add constraint subscribers_owner_id_id_key UNIQUE (owner_id, id);
alter table public.wallet_entries add constraint wallet_entries_owner_id_id_key UNIQUE (owner_id, id);
alter table public.accountants add constraint accountants_name_check CHECK (((char_length(name) >= 1) AND (char_length(name) <= 120)));
alter table public.accountants add constraint accountants_phone_check CHECK ((char_length(phone) <= 40));
alter table public.activity_log add constraint activity_log_action_check CHECK ((char_length(action) <= 80));
alter table public.activity_log add constraint activity_log_entity_check CHECK ((char_length(entity) <= 80));
alter table public.amp_prices add constraint amp_prices_price_check CHECK ((price >= (0)::numeric));
alter table public.boards add constraint boards_name_check CHECK (((char_length(name) >= 1) AND (char_length(name) <= 120)));
alter table public.boards add constraint boards_notes_check CHECK ((char_length(notes) <= 2000));
alter table public.debts add constraint debts_amount_check CHECK ((amount > (0)::numeric));
alter table public.debts add constraint debts_month_check CHECK ((month = (date_trunc('month'::text, (month)::timestamp with time zone))::date));
alter table public.debts add constraint debts_note_check CHECK ((char_length(note) <= 1000));
alter table public.ops_entries add constraint ops_entries_kind_check CHECK ((kind = ANY (ARRAY['fuel_in'::text, 'fuel_out'::text, 'run'::text, 'service'::text])));
alter table public.ops_entries add constraint ops_entries_value_check CHECK ((value > (0)::numeric));
alter table public.payments add constraint payments_amount_check CHECK ((amount > (0)::numeric));
alter table public.payments add constraint payments_month_check CHECK ((month = (date_trunc('month'::text, (month)::timestamp with time zone))::date));
alter table public.payments add constraint payments_note_check CHECK ((char_length(note) <= 1000));
alter table public.resources add constraint resources_amount_check CHECK ((amount > (0)::numeric));
alter table public.resources add constraint resources_kind_check CHECK ((kind = ANY (ARRAY['fuel'::text, 'maintenance'::text, 'expense'::text, 'salary'::text, 'other'::text])));
alter table public.resources add constraint resources_month_check CHECK ((month = (date_trunc('month'::text, (month)::timestamp with time zone))::date));
alter table public.resources add constraint resources_note_check CHECK ((char_length(note) <= 1000));
alter table public.sub_types add constraint sub_types_amp_price_check CHECK ((amp_price >= (0)::numeric));
alter table public.sub_types add constraint sub_types_name_check CHECK (((char_length(name) >= 1) AND (char_length(name) <= 80)));
alter table public.subscribers add constraint subscribers_address_check CHECK ((char_length(address) <= 300));
alter table public.subscribers add constraint subscribers_amps_check CHECK ((amps >= (0)::numeric));
alter table public.subscribers add constraint subscribers_name_check CHECK (((char_length(name) >= 1) AND (char_length(name) <= 160)));
alter table public.subscribers add constraint subscribers_notes_check CHECK ((char_length(notes) <= 2000));
alter table public.subscribers add constraint subscribers_phone_check CHECK ((char_length(phone) <= 40));
alter table public.wallet_entries add constraint wallet_entries_amount_check CHECK ((amount >= (0)::numeric));
alter table public.wallet_entries add constraint wallet_entries_kind_check CHECK ((kind = ANY (ARRAY['deposit'::text, 'withdraw'::text])));
alter table public.wallet_entries add constraint wallet_entries_note_check CHECK ((char_length(note) <= 1000));
alter table public.accountant_links add constraint accountant_links_accountant_id_fkey FOREIGN KEY (accountant_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.accountant_links add constraint accountant_links_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.accountants add constraint accountants_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.activity_log add constraint activity_log_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.amp_prices add constraint amp_prices_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.amp_prices add constraint amp_prices_owner_id_sub_type_id_fkey FOREIGN KEY (owner_id, sub_type_id) REFERENCES sub_types(owner_id, id) ON DELETE CASCADE;
alter table public.boards add constraint boards_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.debts add constraint debts_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.debts add constraint debts_owner_id_subscriber_id_fkey FOREIGN KEY (owner_id, subscriber_id) REFERENCES subscribers(owner_id, id) ON DELETE CASCADE;
alter table public.licenses add constraint licenses_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.ops_entries add constraint ops_entries_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.payments add constraint payments_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.payments add constraint payments_owner_id_subscriber_id_fkey FOREIGN KEY (owner_id, subscriber_id) REFERENCES subscribers(owner_id, id) ON DELETE CASCADE;
alter table public.profiles add constraint profiles_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.resources add constraint resources_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.sub_types add constraint sub_types_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.subscribers add constraint subscribers_owner_id_board_id_fkey FOREIGN KEY (owner_id, board_id) REFERENCES boards(owner_id, id) ON DELETE SET NULL (board_id);
alter table public.subscribers add constraint subscribers_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
alter table public.subscribers add constraint subscribers_owner_id_sub_type_id_fkey FOREIGN KEY (owner_id, sub_type_id) REFERENCES sub_types(owner_id, id) ON DELETE SET NULL (sub_type_id);
alter table public.wallet_entries add constraint wallet_entries_owner_id_fkey FOREIGN KEY (owner_id) REFERENCES auth.users(id) ON DELETE CASCADE;
CREATE INDEX accountants_delta_idx ON public.accountants USING btree (owner_id, updated_at, id);
CREATE INDEX activity_log_delta_idx ON public.activity_log USING btree (owner_id, updated_at, id);
CREATE INDEX amp_prices_delta_idx ON public.amp_prices USING btree (owner_id, updated_at, id);
CREATE INDEX amp_prices_type_idx ON public.amp_prices USING btree (owner_id, sub_type_id);
CREATE INDEX boards_delta_idx ON public.boards USING btree (owner_id, updated_at, id);
CREATE INDEX debts_delta_idx ON public.debts USING btree (owner_id, updated_at, id);
CREATE INDEX debts_sub_idx ON public.debts USING btree (owner_id, subscriber_id);
CREATE INDEX fuses_owner_updated ON public.fuses USING btree (owner_id, updated_at);
CREATE INDEX manual_debts_owner_updated ON public.manual_debts USING btree (owner_id, updated_at);
CREATE INDEX ops_entries_owner_upd ON public.ops_entries USING btree (owner_id, updated_at);
CREATE INDEX payments_delta_idx ON public.payments USING btree (owner_id, updated_at, id);
CREATE INDEX payments_sub_idx ON public.payments USING btree (owner_id, subscriber_id);
CREATE INDEX purge_log_owner_time ON public.purge_log USING btree (owner_id, purged_at);
CREATE INDEX resources_delta_idx ON public.resources USING btree (owner_id, updated_at, id);
CREATE INDEX sub_types_delta_idx ON public.sub_types USING btree (owner_id, updated_at, id);
CREATE INDEX subscribers_board_idx ON public.subscribers USING btree (owner_id, board_id);
CREATE INDEX subscribers_delta_idx ON public.subscribers USING btree (owner_id, updated_at, id);
CREATE UNIQUE INDEX subscribers_public_token_key ON public.subscribers USING btree (public_token);
CREATE INDEX subscribers_type_idx ON public.subscribers USING btree (owner_id, sub_type_id);
CREATE INDEX wallet_entries_delta_idx ON public.wallet_entries USING btree (owner_id, updated_at, id);
CREATE OR REPLACE FUNCTION public.acc_boards()
 RETURNS uuid[]
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select case when jsonb_typeof(l.perms->'boards') = 'array' and jsonb_array_length(l.perms->'boards') > 0
    then coalesce((select array_agg(e::uuid) from jsonb_array_elements_text(l.perms->'boards') e
                   where e ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'), '{}'::uuid[])
    end
  from public.accountant_links l
  where l.accountant_id = (select auth.uid()) and l.active
$function$
;
CREATE OR REPLACE FUNCTION public.acc_can(p_perm text)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select coalesce((select (l.perms ->> p_perm)::boolean from public.accountant_links l
    where l.accountant_id = (select auth.uid()) and l.active), false);
$function$
;
CREATE OR REPLACE FUNCTION public.acc_note_ok(p_sub uuid, p_note text)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select case
    when p_note is null or left(p_note,1) not in ('⊘','◈','⊕') then true
    when public.acc_can('paycustom') or public.acc_can('manager') then true
    when p_note like '◈−%' or p_note like '⊘ تسديد من الرصيد%' then
      exists (select 1 from public.payments x where x.subscriber_id = p_sub and x.deleted_at is null
              and x.note like '◈%' and x.note not like '◈−%')
    else false end
$function$
;
CREATE OR REPLACE FUNCTION public.acc_owner()
 RETURNS uuid
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select l.owner_id from public.accountant_links l
  where l.accountant_id = (select auth.uid()) and l.active
    and exists (select 1 from public.licenses x where x.owner_id = l.owner_id and x.active and now() >= x.starts_at and now() < x.expires_at)
    and not exists (select 1 from public.profiles p where p.owner_id = l.owner_id and p.deleted_at is not null);
$function$
;
CREATE OR REPLACE FUNCTION public.acc_sub_in_scope(p_sub uuid)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select case when public.acc_boards() is null then true
    else exists (select 1 from public.subscribers s where s.id = p_sub and s.board_id = any(public.acc_boards())) end
$function$
;
CREATE OR REPLACE FUNCTION public.has_active_license()
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select exists (
    select 1 from public.licenses l
    where l.owner_id = (select auth.uid()) and l.active
      and now() >= l.starts_at and now() < l.expires_at
      and not exists (select 1 from public.profiles p where p.owner_id = l.owner_id and p.deleted_at is not null)
  );
$function$
;
CREATE OR REPLACE FUNCTION public.is_my_owner(p_owner uuid)
 RETURNS boolean
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  select exists (select 1 from public.accountant_links l
                 where l.accountant_id = auth.uid() and l.owner_id = p_owner and l.active)
$function$
;
CREATE OR REPLACE FUNCTION public.manual_debts_touch()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO 'public'
AS $function$ begin new.updated_at := clock_timestamp(); return new; end $function$
;
CREATE OR REPLACE FUNCTION public.purge_old_bin()
 RETURNS integer
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare n int := 0; c int; t text;
begin
  foreach t in array array['boards','fuses','manual_debts','sub_types','amp_prices'] loop
    execute format('with d as (delete from public.%I where deleted_at is not null and deleted_at < now() - interval ''15 days'' returning owner_id, id)
                    insert into public.purge_log(owner_id, tbl, row_id) select owner_id, %L, id from d on conflict do nothing', t, t);
    get diagnostics c = row_count; n := n + c;
  end loop;
  delete from public.purge_log where purged_at < now() - interval '120 days';
  return n;
end $function$
;
CREATE OR REPLACE FUNCTION public.subscriber_statement(p_token uuid)
 RETURNS json
 LANGUAGE sql
 STABLE SECURITY DEFINER
 SET search_path TO ''
AS $function$
  with c as (
    select s.*, coalesce(t.amp_price, 0) as base,
      (s.created_at at time zone 'Asia/Baghdad')::date as cdate,
      date_trunc('month', s.created_at at time zone 'Asia/Baghdad')::date as cmonth,
      date_trunc('month', now() at time zone 'Asia/Baghdad')::date as nowm,
      case when extract(day from (s.created_at at time zone 'Asia/Baghdad')) = 1
           then date_trunc('month', s.created_at at time zone 'Asia/Baghdad')::date
           else (date_trunc('month', s.created_at at time zone 'Asia/Baghdad') + interval '1 month')::date end as fstart
    from public.subscribers s
    left join public.sub_types t on t.id = s.sub_type_id
    where s.public_token = p_token and s.deleted_at is null
      and exists (select 1 from public.licenses l where l.owner_id = s.owner_id and l.active and now() >= l.starts_at and now() < l.expires_at)
  ), d as (
    select c.*,
      case
        when c.is_free then 0::numeric
        when c.fixed_amount > 0 then c.fixed_amount::numeric * (select count(*) from generate_series(c.fstart::timestamp, c.nowm::timestamp, interval '1 month'))
        else
          coalesce((select sum(c.amps * a.price) from public.amp_prices a
                    where a.sub_type_id = c.sub_type_id and a.deleted_at is null
                      and date_trunc('month', a.month)::date <= c.nowm
                      and (a.month >= c.cdate or date_trunc('month', a.month)::date > c.cmonth)), 0)
          + case when c.base > 0 then c.amps * c.base * (
              select count(*) from generate_series(c.cmonth::timestamp, c.nowm::timestamp, interval '1 month') g
              where not exists (select 1 from public.amp_prices a where a.sub_type_id = c.sub_type_id and a.deleted_at is null and date_trunc('month', a.month)::date = g::date)
            ) else 0 end
      end
      + coalesce((select sum(m.amount) from public.manual_debts m where m.subscriber_id = c.id and m.deleted_at is null), 0) as due_total,
      case when c.is_free then 0::numeric
           when c.fixed_amount > 0 then c.fixed_amount::numeric
           else c.amps * coalesce((select sum(a.price) from public.amp_prices a where a.sub_type_id = c.sub_type_id and a.deleted_at is null and date_trunc('month', a.month)::date = c.nowm), c.base) end as monthly,
      coalesce((select sum(p.amount) from public.payments p where p.subscriber_id = c.id and p.deleted_at is null and left(p.note, 1) is distinct from U&'\2298'), 0) as paid_total,
      coalesce((select sum(p.amount) from public.payments p where p.subscriber_id = c.id and p.deleted_at is null and left(p.note, 1) = U&'\2298'), 0) as waived_total
    from c
  )
  select json_build_object(
    'generator', coalesce(pr.generator_name, ''),
    'name', d.name, 'amps', d.amps, 'price', d.base, 'fixed', d.fixed_amount,
    'monthly', d.monthly, 'due_total', d.due_total, 'paid_total', d.paid_total, 'waived_total', d.waived_total,
    'left', greatest(d.due_total - d.paid_total - d.waived_total, 0),
    'credit', greatest(d.paid_total + d.waived_total - d.due_total, 0),
    'payments', coalesce((select json_agg(json_build_object('month', p.month, 'amount', p.amount, 'at', p.paid_at, 'waive', left(p.note, 1) = U&'\2298') order by p.month desc, p.paid_at desc)
      from (select * from public.payments x where x.subscriber_id = d.id and x.deleted_at is null order by x.month desc, x.paid_at desc limit 36) p), '[]'::json))
  from d
  left join public.profiles pr on pr.owner_id = d.owner_id;
$function$
;
CREATE OR REPLACE FUNCTION public.sync_accountant_ban()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
begin
  if tg_op = 'DELETE' then
    update auth.users set banned_until = 'infinity' where id = old.accountant_id;
    return old;
  end if;
  update auth.users set banned_until = case when new.active then null else 'infinity'::timestamptz end where id = new.accountant_id;
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_amount_immutable()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
begin
  if new.amount is distinct from old.amount then
    raise exception 'amount is immutable';
  end if;
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_edited_at()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
begin
  if tg_op = 'INSERT' then
    new.edited_at := least(coalesce(new.edited_at, now()), now());
  elsif new.edited_at is not distinct from old.edited_at then
    new.edited_at := now();
  else
    new.edited_at := least(new.edited_at, now());
  end if;
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_guard_immutable()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
begin
  if new.owner_id is distinct from old.owner_id then
    raise exception 'owner_id is immutable';
  end if;
  if new.id is distinct from old.id then
    raise exception 'id is immutable';
  end if;
  new.created_at := old.created_at;
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_set_updated_at()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
begin
  new.updated_at := clock_timestamp();
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_value_immutable()
 RETURNS trigger
 LANGUAGE plpgsql
 SET search_path TO ''
AS $function$
begin
  if new.value is distinct from old.value then raise exception 'value is immutable'; end if;
  return new;
end $function$
;
CREATE OR REPLACE FUNCTION public.tg_wallet_actor()
 RETURNS trigger
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO ''
AS $function$
declare me uuid := (select auth.uid()); inhand numeric; st timestamptz;
begin
  if me is null then return new; end if;
  new.created_by := me;
  if me = new.owner_id then return new; end if;
  if new.kind not in ('deposit','withdraw') then raise exception 'invalid wallet entry' using errcode='42501'; end if;
  new.type := ''; new.with_acc := me::text;
  if new.amount <= 0 then raise exception 'invalid amount' using errcode='22023'; end if;
  if new.kind = 'withdraw' then
    select min(created_at) into st from public.wallet_entries where owner_id = new.owner_id and type = 'start' and deleted_at is null;
    select coalesce((select sum(amount) from public.payments
                      where owner_id = new.owner_id and created_by = me and deleted_at is null
                        and created_at >= coalesce(st, 'infinity'::timestamptz)
                        and note not like '⊘%' and note not like '◈%'), 0)
         + coalesce((select sum(case when kind = 'deposit' then amount else -amount end) from public.wallet_entries
                      where owner_id = new.owner_id and deleted_at is null and type = '' and with_acc = me::text and id <> new.id), 0)
         - coalesce((select sum(amount) from public.wallet_entries
                      where owner_id = new.owner_id and deleted_at is null and type like 'settle%' and with_acc = me::text), 0)
      into inhand;
    if new.amount > inhand then raise exception 'withdraw exceeds the cash held' using errcode='23514'; end if;
  end if;
  return new;
end $function$
;
create or replace function public.is_admin() returns boolean language sql stable security definer set search_path to '' as $$ select false $$;
alter table public.accountant_links enable row level security;
alter table public.accountants enable row level security;
alter table public.activity_log enable row level security;
alter table public.amp_prices enable row level security;
alter table public.boards enable row level security;
alter table public.debts enable row level security;
alter table public.fuses enable row level security;
alter table public.licenses enable row level security;
alter table public.manual_debts enable row level security;
alter table public.ops_entries enable row level security;
alter table public.payments enable row level security;
alter table public.profiles enable row level security;
alter table public.purge_log enable row level security;
alter table public.resources enable row level security;
alter table public.sub_types enable row level security;
alter table public.subscribers enable row level security;
alter table public.wallet_entries enable row level security;
create policy acc_links_owner_sel on public.accountant_links as PERMISSIVE for SELECT to public using ((owner_id = ( SELECT auth.uid() AS uid)));
create policy acc_links_self_sel on public.accountant_links as PERMISSIVE for SELECT to public using ((accountant_id = ( SELECT auth.uid() AS uid)));
create policy accountants_del on public.accountants as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy accountants_ins on public.accountants as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy accountants_sel on public.accountants as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy accountants_upd on public.accountants as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy activity_log_ins on public.activity_log as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy activity_log_sel on public.activity_log as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy amp_prices_acc_ins on public.amp_prices as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('prices'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy amp_prices_acc_sel on public.amp_prices as PERMISSIVE for SELECT to authenticated using ((owner_id = ( SELECT acc_owner() AS acc_owner)));
create policy amp_prices_acc_upd on public.amp_prices as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('prices'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('prices'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy amp_prices_del on public.amp_prices as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy amp_prices_ins on public.amp_prices as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy amp_prices_sel on public.amp_prices as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy amp_prices_upd on public.amp_prices as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy boards_acc_ins on public.boards as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('boardsmgr'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy boards_acc_sel on public.boards as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND ((acc_boards() IS NULL) OR (id = ANY (acc_boards())))));
create policy boards_acc_upd on public.boards as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('boardsmgr'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('boardsmgr'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy boards_del on public.boards as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy boards_ins on public.boards as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy boards_sel on public.boards as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy boards_upd on public.boards as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy debts_del on public.debts as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy debts_ins on public.debts as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy debts_sel on public.debts as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy debts_upd on public.debts as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy fuses_acc_ins on public.fuses as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('boardsmgr'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy fuses_acc_sel on public.fuses as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND ((acc_boards() IS NULL) OR (board_id = ANY (acc_boards())))));
create policy fuses_acc_upd on public.fuses as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('boardsmgr'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('boardsmgr'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy fuses_del on public.fuses as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy fuses_ins on public.fuses as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy fuses_sel on public.fuses as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy fuses_upd on public.fuses as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy licenses_acc_read on public.licenses as PERMISSIVE for SELECT to public using (is_my_owner(owner_id));
create policy licenses_select on public.licenses as PERMISSIVE for SELECT to authenticated using ((owner_id = ( SELECT auth.uid() AS uid)));
create policy manual_debts_acc_sel on public.manual_debts as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND ((acc_boards() IS NULL) OR acc_sub_in_scope(subscriber_id))));
create policy manual_debts_del on public.manual_debts as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy manual_debts_ins on public.manual_debts as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy manual_debts_sel on public.manual_debts as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy manual_debts_upd on public.manual_debts as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy ops_entries_del on public.ops_entries as PERMISSIVE for DELETE to public using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy ops_entries_ins on public.ops_entries as PERMISSIVE for INSERT to public with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy ops_entries_sel on public.ops_entries as PERMISSIVE for SELECT to public using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy ops_entries_upd on public.ops_entries as PERMISSIVE for UPDATE to public using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy payments_acc_ins on public.payments as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (created_by = ( SELECT auth.uid() AS uid)) AND (acc_can('pay'::text) OR acc_can('manager'::text)) AND ((acc_boards() IS NULL) OR acc_sub_in_scope(subscriber_id)) AND acc_note_ok(subscriber_id, note)));
create policy payments_acc_sel on public.payments as PERMISSIVE for SELECT to public using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND ((acc_boards() IS NULL) OR acc_sub_in_scope(subscriber_id))));
create policy payments_del on public.payments as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy payments_ins on public.payments as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy payments_sel on public.payments as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy payments_upd on public.payments as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy profiles_acc_read on public.profiles as PERMISSIVE for SELECT to public using (is_my_owner(owner_id));
create policy profiles_select on public.profiles as PERMISSIVE for SELECT to authenticated using ((owner_id = ( SELECT auth.uid() AS uid)));
create policy purge_log_sel on public.purge_log as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) OR (owner_id = ( SELECT acc_owner() AS acc_owner))));
create policy resources_acc_ins on public.resources as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('resources'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy resources_acc_sel on public.resources as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('resources'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy resources_acc_upd on public.resources as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('resources'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('resources'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy resources_del on public.resources as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy resources_ins on public.resources as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy resources_sel on public.resources as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy resources_upd on public.resources as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy sub_types_acc_ins on public.sub_types as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('prices'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy sub_types_acc_sel on public.sub_types as PERMISSIVE for SELECT to public using ((owner_id = ( SELECT acc_owner() AS acc_owner)));
create policy sub_types_acc_upd on public.sub_types as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('prices'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('prices'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy sub_types_del on public.sub_types as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy sub_types_ins on public.sub_types as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy sub_types_sel on public.sub_types as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy sub_types_upd on public.sub_types as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy subscribers_acc_ins on public.subscribers as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (acc_can('boardsmgr'::text) OR acc_can('manager'::text)) AND ((acc_boards() IS NULL) OR (board_id = ANY (acc_boards())))));
create policy subscribers_acc_sel on public.subscribers as PERMISSIVE for SELECT to public using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND ((acc_boards() IS NULL) OR (board_id = ANY (acc_boards())))));
create policy subscribers_acc_upd on public.subscribers as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (acc_can('editsub'::text) OR acc_can('manager'::text)) AND ((acc_boards() IS NULL) OR (board_id = ANY (acc_boards()))))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (acc_can('manager'::text) OR (acc_can('editsub'::text) AND (deleted_at IS NULL))) AND ((acc_boards() IS NULL) OR (board_id = ANY (acc_boards())))));
create policy subscribers_del on public.subscribers as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy subscribers_ins on public.subscribers as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy subscribers_sel on public.subscribers as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy subscribers_upd on public.subscribers as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy wallet_acc_ins on public.wallet_entries as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('balance'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy wallet_acc_sel on public.wallet_entries as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('wallet'::text) AS acc_can) OR ( SELECT acc_can('balance'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can))));
create policy wallet_acc_upd on public.wallet_entries as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('balance'::text) AS acc_can) OR ( SELECT acc_can('manager'::text) AS acc_can)))) with check (((owner_id = ( SELECT acc_owner() AS acc_owner)) AND (( SELECT acc_can('manager'::text) AS acc_can) OR (( SELECT acc_can('balance'::text) AS acc_can) AND (deleted_at IS NULL)))));
create policy wallet_entries_del on public.wallet_entries as PERMISSIVE for DELETE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND (deleted_at IS NOT NULL) AND ( SELECT has_active_license() AS has_active_license)));
create policy wallet_entries_ins on public.wallet_entries as PERMISSIVE for INSERT to authenticated with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy wallet_entries_sel on public.wallet_entries as PERMISSIVE for SELECT to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
create policy wallet_entries_upd on public.wallet_entries as PERMISSIVE for UPDATE to authenticated using (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license))) with check (((owner_id = ( SELECT auth.uid() AS uid)) AND ( SELECT has_active_license() AS has_active_license)));
CREATE TRIGGER accountant_links_ban AFTER DELETE OR UPDATE OF active ON public.accountant_links FOR EACH ROW EXECUTE FUNCTION sync_accountant_ban();
CREATE TRIGGER accountants_guard BEFORE UPDATE ON public.accountants FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER accountants_set_updated BEFORE INSERT OR UPDATE ON public.accountants FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER activity_log_guard BEFORE UPDATE ON public.activity_log FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER activity_log_set_updated BEFORE INSERT OR UPDATE ON public.activity_log FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER amp_prices_guard BEFORE UPDATE ON public.amp_prices FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER amp_prices_set_updated BEFORE INSERT OR UPDATE ON public.amp_prices FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER boards_guard BEFORE UPDATE ON public.boards FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER boards_set_updated BEFORE INSERT OR UPDATE ON public.boards FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER debts_amount_guard BEFORE UPDATE ON public.debts FOR EACH ROW EXECUTE FUNCTION tg_amount_immutable();
CREATE TRIGGER debts_guard BEFORE UPDATE ON public.debts FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER debts_set_updated BEFORE INSERT OR UPDATE ON public.debts FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER fuses_set_updated BEFORE UPDATE ON public.fuses FOR EACH ROW EXECUTE FUNCTION manual_debts_touch();
CREATE TRIGGER licenses_set_updated BEFORE INSERT OR UPDATE ON public.licenses FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER manual_debts_set_updated BEFORE UPDATE ON public.manual_debts FOR EACH ROW EXECUTE FUNCTION manual_debts_touch();
CREATE TRIGGER ops_entries_guard BEFORE UPDATE ON public.ops_entries FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER ops_entries_upd_at BEFORE UPDATE ON public.ops_entries FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER ops_entries_value_guard BEFORE UPDATE ON public.ops_entries FOR EACH ROW EXECUTE FUNCTION tg_value_immutable();
CREATE TRIGGER payments_amount_guard BEFORE UPDATE ON public.payments FOR EACH ROW EXECUTE FUNCTION tg_amount_immutable();
CREATE TRIGGER payments_guard BEFORE UPDATE ON public.payments FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER payments_set_updated BEFORE INSERT OR UPDATE ON public.payments FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER profiles_set_updated BEFORE INSERT OR UPDATE ON public.profiles FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER resources_amount_guard BEFORE UPDATE ON public.resources FOR EACH ROW EXECUTE FUNCTION tg_amount_immutable();
CREATE TRIGGER resources_guard BEFORE UPDATE ON public.resources FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER resources_set_updated BEFORE INSERT OR UPDATE ON public.resources FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER sub_types_guard BEFORE UPDATE ON public.sub_types FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER sub_types_set_updated BEFORE INSERT OR UPDATE ON public.sub_types FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER subscribers_guard BEFORE UPDATE ON public.subscribers FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER subscribers_set_updated BEFORE INSERT OR UPDATE ON public.subscribers FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER wallet_entries_actor BEFORE INSERT ON public.wallet_entries FOR EACH ROW EXECUTE FUNCTION tg_wallet_actor();
CREATE TRIGGER wallet_entries_amount_guard BEFORE UPDATE ON public.wallet_entries FOR EACH ROW EXECUTE FUNCTION tg_amount_immutable();
CREATE TRIGGER wallet_entries_guard BEFORE UPDATE ON public.wallet_entries FOR EACH ROW EXECUTE FUNCTION tg_guard_immutable();
CREATE TRIGGER wallet_entries_set_updated BEFORE INSERT OR UPDATE ON public.wallet_entries FOR EACH ROW EXECUTE FUNCTION tg_set_updated_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.boards FOR EACH ROW EXECUTE FUNCTION tg_edited_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.fuses FOR EACH ROW EXECUTE FUNCTION tg_edited_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.sub_types FOR EACH ROW EXECUTE FUNCTION tg_edited_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.amp_prices FOR EACH ROW EXECUTE FUNCTION tg_edited_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.manual_debts FOR EACH ROW EXECUTE FUNCTION tg_edited_at();
CREATE TRIGGER zz_edited_at BEFORE INSERT OR UPDATE ON public.subscribers FOR EACH ROW EXECUTE FUNCTION tg_edited_at();

-- ===== hardening: nothing is open to the public key (anon), the same lesson as migration 009 in the POS cloud
revoke all on all tables    in schema public from anon;
revoke all on all functions in schema public from anon, public;
revoke all on all sequences in schema public from anon;
alter default privileges in schema public revoke all on tables    from anon;
alter default privileges in schema public revoke all on functions from anon, public;
-- helpers used inside row policies must run for signed-in users
grant execute on function public.acc_boards(), public.acc_can(text), public.acc_note_ok(uuid, text),
  public.acc_owner(), public.acc_sub_in_scope(uuid), public.has_active_license(),
  public.is_admin(), public.is_my_owner(uuid) to authenticated;
grant execute on function public.subscriber_statement(uuid) to anon, authenticated;
-- the account mirror (profiles, licenses, accountant links) is written only by the central cloud (service role)
revoke truncate, references, trigger on all tables in schema public from authenticated, anon;
revoke insert, update, delete on public.profiles, public.licenses, public.accountant_links from authenticated;
alter default privileges in schema public revoke truncate, references, trigger on tables from authenticated, anon;

-- daily cleanup of old recycle-bin rows (only if the scheduler extension is available)
do $$ begin
  if exists (select 1 from pg_extension where extname = 'pg_cron') then
    perform cron.schedule('gp_purge_old_bin', '30 0 * * *', 'select public.purge_old_bin()');
  end if;
exception when others then null; end $$;
