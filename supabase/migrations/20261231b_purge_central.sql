-- Deleting an owner's data from the central cloud AFTER the account lives on its private cloud.
-- Only callable by the server (service role). The edge function cloud-admin checks, row by row, that the private cloud
-- holds every central row before it calls this. Accounts, passwords, licenses, accountant links and the cloud link stay.

alter table public.owner_clouds add column if not exists central_purged_at timestamptz;

create or replace function public.gp_purge_central(p_owner uuid) returns jsonb
language plpgsql security definer set search_path to '' as $$
declare
  t text;
  n bigint;
  out jsonb := '{}'::jsonb;
begin
  if p_owner is null then raise exception 'bad_owner'; end if;
  -- never touch an account whose data is still live on the central cloud
  if not exists (select 1 from public.owner_clouds c where c.owner_id = p_owner and c.mode = 'private') then
    raise exception 'not_moved';
  end if;
  -- children first
  foreach t in array array['payments','debts','manual_debts','wallet_entries','resources','ops_entries','activity_log',
                           'subscribers','fuses','boards','amp_prices','sub_types','accountants','purge_log'] loop
    execute format('delete from public.%I where owner_id = $1', t) using p_owner;
    get diagnostics n = row_count;
    out := out || jsonb_build_object(t, n);
  end loop;
  update public.owner_clouds set central_purged_at = now() where owner_id = p_owner;
  return out;
end $$;

revoke all on function public.gp_purge_central(uuid) from public, anon, authenticated;
grant execute on function public.gp_purge_central(uuid) to service_role;
