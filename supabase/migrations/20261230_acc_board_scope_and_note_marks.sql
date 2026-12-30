-- Applied to the live project on 2026-12-30.
-- Accountant board scope (perms->'boards') and payment-note marks enforced by the server.
-- Accountants with no 'boards' key (all existing ones) are unaffected.

create or replace function public.acc_boards() returns uuid[]
language sql stable security definer set search_path to '' as $$
  select case when jsonb_typeof(l.perms->'boards') = 'array' and jsonb_array_length(l.perms->'boards') > 0
    then coalesce((select array_agg(e::uuid) from jsonb_array_elements_text(l.perms->'boards') e
                   where e ~* '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'), '{}'::uuid[])
    end
  from public.accountant_links l
  where l.accountant_id = (select auth.uid()) and l.active
$$;

create or replace function public.acc_sub_in_scope(p_sub uuid) returns boolean
language sql stable security definer set search_path to '' as $$
  select case when public.acc_boards() is null then true
    else exists (select 1 from public.subscribers s where s.id = p_sub and s.board_id = any(public.acc_boards())) end
$$;

create or replace function public.acc_note_ok(p_sub uuid, p_note text) returns boolean
language sql stable security definer set search_path to '' as $$
  select case
    when p_note is null or left(p_note,1) not in ('⊘','◈','⊕') then true
    when public.acc_can('paycustom') or public.acc_can('manager') then true
    when p_note like '◈−%' or p_note like '⊘ تسديد من الرصيد%' then
      exists (select 1 from public.payments x where x.subscriber_id = p_sub and x.deleted_at is null
              and x.note like '◈%' and x.note not like '◈−%')
    else false end
$$;

revoke all on function public.acc_boards(), public.acc_sub_in_scope(uuid), public.acc_note_ok(uuid, text) from public, anon;
grant execute on function public.acc_boards(), public.acc_sub_in_scope(uuid), public.acc_note_ok(uuid, text) to authenticated;

drop policy subscribers_acc_sel on public.subscribers;
create policy subscribers_acc_sel on public.subscribers for select to public
  using (owner_id = (select public.acc_owner()) and (public.acc_boards() is null or board_id = any(public.acc_boards())));

drop policy subscribers_acc_ins on public.subscribers;
create policy subscribers_acc_ins on public.subscribers for insert to authenticated
  with check (owner_id = (select public.acc_owner()) and (public.acc_can('boardsmgr') or public.acc_can('manager'))
    and (public.acc_boards() is null or board_id = any(public.acc_boards())));

drop policy subscribers_acc_upd on public.subscribers;
create policy subscribers_acc_upd on public.subscribers for update to authenticated
  using (owner_id = (select public.acc_owner()) and (public.acc_can('editsub') or public.acc_can('manager'))
    and (public.acc_boards() is null or board_id = any(public.acc_boards())))
  with check (owner_id = (select public.acc_owner()) and (public.acc_can('manager') or (public.acc_can('editsub') and deleted_at is null))
    and (public.acc_boards() is null or board_id = any(public.acc_boards())));

drop policy payments_acc_sel on public.payments;
create policy payments_acc_sel on public.payments for select to public
  using (owner_id = (select public.acc_owner()) and (public.acc_boards() is null or public.acc_sub_in_scope(subscriber_id)));

drop policy payments_acc_ins on public.payments;
create policy payments_acc_ins on public.payments for insert to authenticated
  with check (owner_id = (select public.acc_owner()) and created_by = (select auth.uid())
    and (public.acc_can('pay') or public.acc_can('manager'))
    and (public.acc_boards() is null or public.acc_sub_in_scope(subscriber_id))
    and public.acc_note_ok(subscriber_id, note));

drop policy manual_debts_acc_sel on public.manual_debts;
create policy manual_debts_acc_sel on public.manual_debts for select to authenticated
  using (owner_id = (select public.acc_owner()) and (public.acc_boards() is null or public.acc_sub_in_scope(subscriber_id)));

drop policy boards_acc_sel on public.boards;
create policy boards_acc_sel on public.boards for select to authenticated
  using (owner_id = (select public.acc_owner()) and (public.acc_boards() is null or id = any(public.acc_boards())));

drop policy fuses_acc_sel on public.fuses;
create policy fuses_acc_sel on public.fuses for select to authenticated
  using (owner_id = (select public.acc_owner()) and (public.acc_boards() is null or board_id = any(public.acc_boards())));

-- rollback: re-create the previous policies (owner_id = (select acc_owner()) only; payments insert without board/note checks).
