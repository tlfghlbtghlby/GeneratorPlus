-- Private clouds, part 2 (central project). Additive: nothing changes for any owner who has no private cloud.
create extension if not exists pg_net with schema extensions;

alter table public.owner_clouds add column if not exists copy_started_at timestamptz;

-- 1) queue of owners whose private-cloud mirror must be refreshed (profile / license / accountant changed)
create table if not exists public.cloud_sync_queue (owner_id uuid primary key, queued_at timestamptz not null default now());
alter table public.cloud_sync_queue enable row level security;
revoke all on public.cloud_sync_queue from anon, authenticated;

-- 2) hash of the token that the scheduler uses to call the sync action (the raw token lives only in the scheduler command)
create table if not exists public.cloud_sync_auth (id int primary key default 1 check (id = 1), token_hash text not null);
alter table public.cloud_sync_auth enable row level security;
revoke all on public.cloud_sync_auth from anon, authenticated;

create or replace function public.gp_enqueue_cloud_sync() returns trigger
language plpgsql security definer set search_path to '' as $$
declare o uuid := coalesce(case when tg_op = 'DELETE' then null else new.owner_id end, old.owner_id);
begin
  if exists (select 1 from public.owner_clouds c where c.owner_id = o and c.mode = 'private') then
    insert into public.cloud_sync_queue(owner_id) values (o) on conflict (owner_id) do update set queued_at = now();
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

-- 3) once an owner's data lives in the private cloud, an old app that still writes to the central copy is refused
--    with a clear message (instead of silently writing data nobody will read). Server-side jobs (no signed-in user) are not affected.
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

-- 4) scheduler: every minute, only when something is queued
do $$ declare tok text := encode(extensions.gen_random_bytes(24), 'hex'); begin
  insert into public.cloud_sync_auth(id, token_hash) values (1, encode(extensions.digest(tok, 'sha256'), 'hex'))
    on conflict (id) do update set token_hash = excluded.token_hash;
  perform cron.unschedule('gp_cloud_sync') where exists (select 1 from cron.job where jobname = 'gp_cloud_sync');
  perform cron.schedule('gp_cloud_sync', '* * * * *', format(
    $c$select case when exists (select 1 from public.cloud_sync_queue) then net.http_post(url := 'https://xooigohbmeuparymfuaq.supabase.co/functions/v1/cloud-admin', headers := '{"Content-Type":"application/json","x-sync-token":"%s"}'::jsonb, body := '{"action":"sync"}'::jsonb) end$c$, tok));
end $$;
