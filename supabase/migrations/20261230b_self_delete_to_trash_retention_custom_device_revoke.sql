-- NOT YET APPLIED to the live project (the apply request was cancelled twice before the user could see it).
-- 1) Owner deleting his own account goes to the admin trash (recoverable for 30 days) instead of being erased at once.
alter table public.profiles add column if not exists deleted_by_owner boolean not null default false;

create or replace function public.profiles_guard_trash() returns trigger
language plpgsql security definer set search_path to '' as $$
begin
  if auth.uid() is not null and not exists (select 1 from public.admins a where a.user_id = auth.uid())
     and coalesce(current_setting('app.self_trash', true), '') <> 'on' then
    if tg_op = 'INSERT' then
      new.deleted_at := null; new.purge_at := null; new.deleted_by_owner := false;
    else
      new.deleted_at := old.deleted_at; new.purge_at := old.purge_at; new.deleted_by_owner := old.deleted_by_owner;
    end if;
  end if;
  return new;
end $$;

create or replace function public.delete_my_account() returns void
language plpgsql security definer set search_path to '' as $$
declare uid uuid := (select auth.uid());
begin
  if uid is null then raise exception 'not signed in'; end if;
  if exists (select 1 from public.admins where user_id = uid) then
    raise exception 'admin account cannot be deleted here';
  end if;
  if exists (select 1 from public.accountant_links where accountant_id = uid) then
    raise exception 'accountant cannot delete the account' using errcode = '42501';
  end if;
  if not exists (select 1 from public.profiles where owner_id = uid) then raise exception 'owner not found'; end if;
  perform set_config('app.self_trash', 'on', true);
  update public.profiles
     set deleted_at = coalesce(deleted_at, now()), purge_at = coalesce(purge_at, now() + interval '30 days'), deleted_by_owner = true
   where owner_id = uid;
  perform set_config('app.self_trash', 'off', true);
  update auth.users set banned_until = now() + interval '100 years' where id = uid;
  delete from auth.sessions where user_id = uid;
  delete from public.device_sessions where user_id = uid;
end $$;

create or replace function public.admin_restore_owner(p_owner uuid) returns void
language plpgsql security definer set search_path to '' as $$
begin
  if not exists (select 1 from public.admins a where a.user_id = auth.uid()) then raise exception 'not allowed' using errcode='42501'; end if;
  update public.profiles set deleted_at = null, purge_at = null, deleted_by_owner = false where owner_id = p_owner;
  update auth.users set banned_until = null where id = p_owner;
end $$;

-- 2) Retention: any number of months from 1 to 60 can be requested; the admin's approval is bound to the number he reviewed.
create or replace function public.request_retention(p_months integer) returns void
language plpgsql security definer set search_path to '' as $$
declare u uuid := (select auth.uid());
begin
  if u is null or p_months is null or p_months < 1 or p_months > 60 then raise exception 'invalid'; end if;
  if not exists (select 1 from public.profiles where owner_id = u and deleted_at is null) then raise exception 'not allowed'; end if;
  insert into public.owner_retention(owner_id) values (u) on conflict do nothing;
  if (select months from public.owner_retention where owner_id = u) = p_months then
    update public.owner_retention set pending_months = null where owner_id = u;
  else
    update public.owner_retention set pending_months = p_months, requested_at = now() where owner_id = u;
  end if;
end $$;

drop function if exists public.admin_decide_retention(uuid, boolean);
create or replace function public.admin_decide_retention(p_owner uuid, p_approve boolean, p_months integer default null) returns void
language plpgsql security definer set search_path to '' as $$
begin
  if not public.is_admin() then raise exception 'not allowed'; end if;
  if p_months is not null and not exists (select 1 from public.owner_retention where owner_id = p_owner and pending_months = p_months) then
    raise exception 'stale_request: the requested months changed, reload the list';
  end if;
  update public.owner_retention set
    months = case when p_approve then pending_months else months end,
    pending_months = null, decided_at = now()
  where owner_id = p_owner and pending_months is not null;
end $$;
revoke all on function public.admin_decide_retention(uuid, boolean, integer) from public, anon;
grant execute on function public.admin_decide_retention(uuid, boolean, integer) to authenticated;

-- 3) Cancelling a device ends its login on the server, not only a flag the app itself polls.
alter table public.device_sessions add column if not exists session_id uuid;

create or replace function public.ping_device(p_device text, p_name text, p_version text, p_launch boolean) returns boolean
language plpgsql security definer set search_path to '' as $$
declare me uuid := (select auth.uid()); sid uuid;
begin
  if me is null or length(coalesce(p_device,'')) < 8 then return false; end if;
  begin sid := nullif((auth.jwt() ->> 'session_id'), '')::uuid; exception when others then sid := null; end;
  if exists (select 1 from public.device_sessions where user_id = me and device_id = left(p_device,64) and revoked) then
    delete from public.device_sessions where user_id = me and device_id = left(p_device,64);
    return true;
  end if;
  insert into public.device_sessions(user_id, device_id, device_name, app_version, session_id)
  values (me, left(p_device, 64), left(coalesce(p_name,''), 80), left(coalesce(p_version,''), 30), sid)
  on conflict (user_id, device_id) do update set last_seen = now(), device_name = excluded.device_name,
    app_version = excluded.app_version, session_id = coalesce(excluded.session_id, public.device_sessions.session_id),
    opens = public.device_sessions.opens + case when p_launch then 1 else 0 end;
  return false;
end $$;

create or replace function public.revoke_device(p_user uuid, p_device text) returns void
language plpgsql security definer set search_path to '' as $$
declare me uuid := (select auth.uid());
begin
  if me is null then raise exception 'not signed in'; end if;
  if exists (select 1 from public.accountant_links where accountant_id = me) then raise exception 'owners only'; end if;
  if p_user <> me and not exists (select 1 from public.accountant_links where accountant_id = p_user and owner_id = me) then
    raise exception 'not yours';
  end if;
  update public.device_sessions set revoked = true where user_id = p_user and device_id = p_device;
  delete from auth.sessions where user_id = p_user
    and id in (select session_id from public.device_sessions where user_id = p_user and device_id = p_device and session_id is not null);
end $$;
