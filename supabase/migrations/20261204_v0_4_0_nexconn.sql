-- ===========================================================================
-- MakeOut :: 20261204 : v0.4.0 Nexconn chat foundation
--
-- Chat transport is opt-in. The default remains the existing Supabase
-- transport, so a deployment without Nexconn credentials keeps working.
--
-- The Nexconn user id is deterministic: the Supabase UUID with dashes removed.
-- That makes the mapping stable across reinstalls and devices without trusting
-- a client-supplied id. The mapping table is an audit/backfill record, not a
-- second source of truth.
-- ===========================================================================

create table if not exists public.nexconn_user_mapping (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    nexconn_user_id text not null unique,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

alter table public.nexconn_user_mapping enable row level security;
-- No client policies. Only the nexconn-token edge function (service role)
-- reads or writes this table.

comment on table public.nexconn_user_mapping is
    'Stable Supabase UUID -> Nexconn user id mapping. Written by the trusted backend.';

insert into public.application_configuration (key, value, description) values
    ('nexconn_enabled', 'false'::jsonb,
     'Server-side switch for Nexconn chat. Requires NEXCONN_* function secrets.'),
    ('chat_provider', '"supabase"'::jsonb,
     'Active chat transport advertised to clients: "supabase" or "nexconn".')
on conflict (key) do nothing;

-- Clients may read the active transport but never write it.
create or replace function public.get_chat_config()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select jsonb_build_object(
        'provider', public.app_config_text('chat_provider', 'supabase'),
        'nexconn_enabled', public.app_config_text('nexconn_enabled', 'false') = 'true'
    );
$$;

revoke all on function public.get_chat_config() from public, anon;
grant execute on function public.get_chat_config() to authenticated;

notify pgrst, 'reload schema';
