-- Finding 33: every wallet movement records who made it, and an accountant can only take out cash that he holds.
alter table public.wallet_entries add column if not exists created_by uuid;

create or replace function public.tg_wallet_actor() returns trigger
language plpgsql security definer set search_path to '' as $$
declare me uuid := (select auth.uid()); inhand numeric; st timestamptz;
begin
  if me is null then return new; end if;                       -- server-side jobs keep what they wrote
  new.created_by := me;                                         -- never taken from the caller
  if me = new.owner_id then return new; end if;                 -- the owner: nothing else changes
  -- an accountant: only a plain deposit or withdrawal, always recorded under his own name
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
end $$;

drop trigger if exists wallet_entries_actor on public.wallet_entries;
create trigger wallet_entries_actor before insert on public.wallet_entries for each row execute function public.tg_wallet_actor();
