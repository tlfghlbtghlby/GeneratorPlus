-- Private cloud schema v2: explicit table grants.
-- Newer Supabase projects do not give the API roles access to new public tables by themselves,
-- so every grant the app needs is stated here. Row-level security still decides which rows a signed-in user sees.
grant usage on schema public to anon, authenticated, service_role;

-- the central cloud (service role) writes the account mirror and copies the data
grant all on all tables in schema public to service_role;
grant all on all sequences in schema public to service_role;
grant execute on all functions in schema public to service_role;
alter default privileges in schema public grant all on tables to service_role;
alter default privileges in schema public grant all on sequences to service_role;
alter default privileges in schema public grant execute on functions to service_role;

-- signed-in owners and accountants: ordinary row access, narrowed by the row policies
grant select, insert, update, delete on all tables in schema public to authenticated;
-- the account mirror is read-only for them
revoke insert, update, delete on public.profiles, public.licenses, public.accountant_links from authenticated;
revoke truncate, references, trigger on all tables in schema public from authenticated, anon;
do $$ begin
  if to_regclass('public._gp_schema') is not null then
    execute 'revoke all on public._gp_schema from anon, authenticated';
  end if;
end $$;
