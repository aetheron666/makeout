-- ===========================================================================
-- MakeOut :: 20261214 :: v0.8.1
-- Authenticated privacy-request channel.
--
-- Why this exists
-- ---------------
-- The Privacy Policy and Terms identify the operator as Athros and route every
-- privacy, grievance and legal-contact request through the app itself, so the
-- documents do not have to publish an invented support email address.
--
-- That promise is only honest if the channel actually stores and routes the
-- request. This migration adds one narrow table plus three member-facing RPCs
-- and two admin RPCs. Members can create a request and read only their own; they
-- can never set a status, read another member's request, or delete a record.
-- ===========================================================================

create table if not exists public.privacy_requests (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    reference text not null unique,
    request_type text not null,
    details text not null,
    status text not null default 'submitted',
    resolution_note text,
    requested_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    processed_at timestamptz,
    processed_by uuid references public.profiles (id) on delete set null,
    constraint privacy_request_type_chk check (
        request_type in (
            'access', 'correction', 'deletion',
            'consent_withdrawal', 'complaint'
        )
    ),
    constraint privacy_request_status_chk check (
        status in (
            'submitted', 'under_review', 'more_information_required',
            'completed', 'rejected'
        )
    ),
    constraint privacy_request_details_len check (
        char_length(details) between 1 and 4000
    )
);

create index if not exists privacy_requests_user_idx
    on public.privacy_requests (user_id, requested_at desc);
create index if not exists privacy_requests_status_idx
    on public.privacy_requests (status, requested_at);

drop trigger if exists privacy_request_touch on public.privacy_requests;
create trigger privacy_request_touch
    before update on public.privacy_requests
    for each row execute function public.touch_updated_at();

alter table public.privacy_requests enable row level security;

-- Read-only for the member who created it, plus admins. There is deliberately
-- no insert/update/delete policy: the RPCs below are the only writers.
drop policy if exists privacy_requests_read_own on public.privacy_requests;
create policy privacy_requests_read_own on public.privacy_requests
    for select to authenticated
    using (user_id = auth.uid() or public.is_admin(auth.uid()));

-- ---------------------------------------------------------------------------
-- submit_privacy_request
--
-- One reference number per request. A repeat submission of the same type
-- within 24 hours returns the open request instead of spamming the queue.
-- ---------------------------------------------------------------------------
create or replace function public.submit_privacy_request(
    p_type text,
    p_details text
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_type text := lower(btrim(coalesce(p_type, '')));
    v_details text := btrim(coalesce(p_details, ''));
    v_existing public.privacy_requests;
    v_reference text;
    v_row public.privacy_requests;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    if v_type not in (
        'access', 'correction', 'deletion',
        'consent_withdrawal', 'complaint'
    ) then
        raise exception 'invalid_request_type' using errcode = '22023';
    end if;

    if char_length(v_details) < 5 then
        raise exception 'request_details_too_short' using errcode = '22023';
    end if;
    if char_length(v_details) > 4000 then
        raise exception 'request_details_too_long' using errcode = '22023';
    end if;

    select * into v_existing
    from public.privacy_requests
    where user_id = v_user
      and request_type = v_type
      and requested_at > now() - interval '24 hours'
      and status in ('submitted', 'under_review', 'more_information_required')
    order by requested_at desc
    limit 1;

    if found then
        return jsonb_build_object(
            'ok', true,
            'duplicate', true,
            'reference', v_existing.reference,
            'status', v_existing.status,
            'requested_at', v_existing.requested_at
        );
    end if;

    v_reference := 'MO-PRIV-' || upper(substr(replace(gen_random_uuid()::text, '-', ''), 1, 10));

    insert into public.privacy_requests (user_id, reference, request_type, details)
    values (v_user, v_reference, v_type, v_details)
    returning * into v_row;

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (
        v_user,
        'privacy_request_submitted',
        'privacy_request',
        v_row.id,
        jsonb_build_object('type', v_type, 'reference', v_reference)
    );

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'reference', v_reference,
        'status', v_row.status,
        'requested_at', v_row.requested_at
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- get_my_privacy_requests: the member's own history, newest first.
-- ---------------------------------------------------------------------------
create or replace function public.get_my_privacy_requests()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_rows jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'reference', r.reference,
        'type', r.request_type,
        'status', r.status,
        'details', r.details,
        'resolution_note', r.resolution_note,
        'requested_at', r.requested_at,
        'updated_at', r.updated_at
    ) order by r.requested_at desc), '[]'::jsonb)
    into v_rows
    from public.privacy_requests r
    where r.user_id = v_user;

    return jsonb_build_object('requests', v_rows);
end;
$$;

-- ---------------------------------------------------------------------------
-- Admin queue. Both functions check is_admin() themselves, so the grant merely
-- lets an authenticated admin call them at all.
-- ---------------------------------------------------------------------------
create or replace function public.admin_list_privacy_requests(
    p_status text default null
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_admin uuid := auth.uid();
    v_rows jsonb;
begin
    if v_admin is null or not public.is_admin(v_admin) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', r.id,
        'reference', r.reference,
        'type', r.request_type,
        'status', r.status,
        'details', r.details,
        'resolution_note', r.resolution_note,
        'display_name', p.display_name,
        'requested_at', r.requested_at,
        'processed_at', r.processed_at
    ) order by r.requested_at desc), '[]'::jsonb)
    into v_rows
    from public.privacy_requests r
    left join public.profiles p on p.id = r.user_id
    where p_status is null or r.status = p_status;

    return v_rows;
end;
$$;

create or replace function public.admin_update_privacy_request(
    p_reference text,
    p_status text,
    p_note text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_admin uuid := auth.uid();
    v_status text := lower(btrim(coalesce(p_status, '')));
    v_note text := nullif(btrim(coalesce(p_note, '')), '');
    v_row public.privacy_requests;
begin
    if v_admin is null or not public.is_admin(v_admin) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    if v_status not in (
        'submitted', 'under_review', 'more_information_required',
        'completed', 'rejected'
    ) then
        raise exception 'invalid_status' using errcode = '22023';
    end if;

    update public.privacy_requests
    set status = v_status,
        resolution_note = coalesce(v_note, resolution_note),
        processed_at = case when v_status in ('completed', 'rejected') then now() else processed_at end,
        processed_by = case when v_status in ('completed', 'rejected') then v_admin else processed_by end
    where reference = btrim(p_reference)
    returning * into v_row;

    if not found then
        raise exception 'request_not_found' using errcode = 'P0002';
    end if;

    insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
    values (
        v_admin,
        'privacy_request_status_changed',
        'privacy_request',
        v_row.id,
        jsonb_build_object('status', v_status)
    );

    return jsonb_build_object('ok', true, 'reference', v_row.reference, 'status', v_row.status);
end;
$$;

revoke all on function public.submit_privacy_request(text, text) from public, anon;
revoke all on function public.get_my_privacy_requests() from public, anon;
revoke all on function public.admin_list_privacy_requests(text) from public, anon, authenticated;
revoke all on function public.admin_update_privacy_request(text, text, text) from public, anon, authenticated;

grant execute on function public.submit_privacy_request(text, text) to authenticated;
grant execute on function public.get_my_privacy_requests() to authenticated;
grant execute on function public.admin_list_privacy_requests(text) to authenticated;
grant execute on function public.admin_update_privacy_request(text, text, text) to authenticated;

notify pgrst, 'reload schema';
