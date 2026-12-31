-- Phase 1: infrastructure for optional per-owner private clouds.
-- Additive only. Existing accounts stay on the central cloud (no row here = central).
-- Nothing here is readable by anon/authenticated: only the cloud-admin edge function (service role) touches it.

create table if not exists public.owner_clouds (
  owner_id        uuid primary key references auth.users(id) on delete cascade,
  project_ref     text not null check (project_ref ~ '^[a-z0-9]{20}$'),
  url             text not null check (url ~ '^https://[a-z0-9]{20}\.supabase\.co$'),
  anon_key        text not null check (length(anon_key) between 20 and 2000),
  token_enc       text not null check (token_enc like 'enc:v1:%'),   -- AES-256-GCM, key lives in function secrets only
  mode            text not null default 'prepared' check (mode in ('prepared','private')),
  schema_version  int  not null default 0,
  data_moved_at   timestamptz,
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now()
);

create table if not exists public.cloud_migrations (
  version     int primary key check (version > 0),
  name        text not null,
  sql         text not null,
  created_at  timestamptz not null default now()
);

alter table public.owner_clouds     enable row level security;
alter table public.cloud_migrations enable row level security;
-- No policies on purpose: RLS denies everything for anon/authenticated; service role bypasses.
revoke all on public.owner_clouds     from anon, authenticated;
revoke all on public.cloud_migrations from anon, authenticated;
