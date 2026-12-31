-- Private clouds, part 2 (central project). Additive: nothing changes for any owner who has no private cloud.
create extension if not exists pg_net with schema extensions;

alter table public.owner_clouds add column if not exists copy_started_at timestamptz;

-- 1) owners whose private-cloud mirror must be refreshed (profile / license / accountant changed)
create table if not exists public.cloud_sync_queue (owner_id uuid primary key, queued_at timestamptz not null default now());
alter table public.cloud_sync_queue enable row level security;
revoke all on public.cloud_sync_queue from anon, authenticated;

-- 2) owners whose account was deleted for good: their private cloud must be wiped. The cloud's details are copied here
--    because the owner_clouds row disappears together with the account.
create table if not exists public.cloud_purge_queue (
  owner_id uuid primary key, project_ref text not null, token_enc text not null, queued_at timestamptz not null default now());
alter table public.cloud_purge_queue enable row level security;
revoke all on public.cloud_purge_queue from anon, authenticated;

-- 3) per-person limit on "give me a login for my private cloud" (20 per 10 minutes)
create table if not exists public.cloud_session_rate (user_id uuid primary key, window_start timestamptz not null default now(), n int not null default 0);
alter table public.cloud_session_rate enable row level security;
revoke all on public.cloud_session_rate from anon, authenticated;

-- 4) secret that lets the database call the sync action by itself (only its hash is kept in the function's reach; the raw value is readable by the database owner only)
create table if not exists public.cloud_sync_auth (id int primary key default 1 check (id = 1), token_hash text not null, token text);
alter table public.cloud_sync_auth add column if not exists token text;
alter table public.cloud_sync_auth enable row level security;
revoke all on public.cloud_sync_auth from anon, authenticated;

-- wakes the sync action right away (asynchronous; the every-minute job below retries anything that failed)
create or replace function public.gp_kick_cloud_sync() returns void
language plpgsql security definer set search_path to '' as $$
declare tok text;
begin
  if not (exists (select 1 from public.cloud_sync_queue) or exists (select 1 from public.cloud_purge_queue)) then return; end if;
  select a.token into tok from public.cloud_sync_auth a where a.id = 1;
  if tok is null then return; end if;
  perform net.http_post(url := 'https://xooigohbmeuparymfuaq.supabase.co/functions/v1/cloud-admin',
    headers := jsonb_build_object('Content-Type', 'application/json', 'x-sync-token', tok),
    body := '{"action":"sync"}'::jsonb);
exception when others then null; -- never let a failed wake-up break the change that triggered it
end $$;
revoke all on function public.gp_kick_cloud_sync() from public, anon, authenticated;

create or replace function public.gp_enqueue_cloud_sync() returns trigger
language plpgsql security definer set search_path to '' as $$
declare o uuid := coalesce(case when tg_op = 'DELETE' then null else new.owner_id end, old.owner_id);
begin
  if exists (select 1 from public.owner_clouds c where c.owner_id = o and c.mode = 'private') then
    insert into public.cloud_sync_queue(owner_id) values (o) on conflict (owner_id) do update set queued_at = now();
    perform public.gp_kick_cloud_sync();
  end if;
  return coalesce(new, old);
end $$;
revoke all on function public.gp_enqueue_cloud_sync() from public, anon, authenticated;

drop trigger if exists zz_cloud_sync on public.profiles;
create trigger zz_cloud_sync after insert or update or delete on public.profiles for each row execute function public.gp_enqueue_cloud_sync();
drop trigger if exists zz_cloud_sync on public.licenses;
create trigger zz_cloud_sync after insert or update or delete on public.licenses for each row execute function public.gp_enqueue_cloud_sync();
drop trigger if exists zz_cloud_sync on public.accountant_links;
create trigger zz_cloud_sync after insert or update or delete on public.accountant_links for each row execute function public.gp_enqueue_cloud_sync();

-- account deleted for good -> wipe the private cloud too
create or replace function public.gp_snapshot_cloud_purge() returns trigger
language plpgsql security definer set search_path to '' as $$
begin
  insert into public.cloud_purge_queue(owner_id, project_ref, token_enc)
    select c.owner_id, c.project_ref, c.token_enc from public.owner_clouds c where c.owner_id = old.owner_id
    on conflict (owner_id) do nothing;
  perform public.gp_kick_cloud_sync();
  return old;
end $$;
revoke all on function public.gp_snapshot_cloud_purge() from public, anon, authenticated;
drop trigger if exists aa_cloud_purge on public.profiles;
create trigger aa_cloud_purge before delete on public.profiles for each row execute function public.gp_snapshot_cloud_purge();

-- once an owner's data lives in the private cloud, an old app that still writes to the central copy is refused
-- with a clear message (instead of silently writing data nobody will read). Server-side jobs (no signed-in user) are not affected.
create or replace function public.gp_block_moved() returns trigger
language plpgsql security definer set search_path to '' as $$
declare o uuid := case when tg_op = 'DELETE' then old.owner_id else new.owner_id end;
begin
  if (select auth.uid()) is not null
     and exists (select 1 from public.owner_clouds c where c.owner_id = o and c.mode = 'private') then
    raise exception 'ACCOUNT_MOVED' using errcode = '42501', hint = 'update the app';
  end if;
  return case when tg_op = 'DELETE' then old else new end;
end $$;
revoke all on function public.gp_block_moved() from public, anon, authenticated;

do $$ declare t text; begin
  foreach t in array array['boards','fuses','sub_types','amp_prices','subscribers','debts','payments','manual_debts','resources','wallet_entries','accountants','activity_log','ops_entries'] loop
    execute format('drop trigger if exists aa_block_moved on public.%I', t);
    execute format('create trigger aa_block_moved before insert or update or delete on public.%I for each row execute function public.gp_block_moved()', t);
  end loop;
end $$;

-- scheduler: every minute, retries whatever is still queued
do $$ declare tok text := encode(extensions.gen_random_bytes(24), 'hex'); begin
  insert into public.cloud_sync_auth(id, token_hash, token) values (1, encode(extensions.digest(tok, 'sha256'), 'hex'), tok)
    on conflict (id) do update set token_hash = excluded.token_hash, token = excluded.token;
  perform cron.unschedule('gp_cloud_sync') where exists (select 1 from cron.job where jobname = 'gp_cloud_sync');
  perform cron.schedule('gp_cloud_sync', '* * * * *', 'select public.gp_kick_cloud_sync()');
end $$;
