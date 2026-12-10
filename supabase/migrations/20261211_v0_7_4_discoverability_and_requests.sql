-- ===========================================================================
-- MakeOut :: 20261211 :: v0.7.4
-- Discoverability after a re-onboarding, and the request lifecycle.
--
-- Root cause this migration closes
-- ------------------------------
-- `delete_my_account()` tombstones the profile so it disappears immediately:
--   deleted_at = now(), is_suspended = true, is_discoverable = false,
--   discovery_paused = true, onboarding_completed = false,
--   photo_approved_count = 0
-- and expects the auth.users row to be removed afterwards by the delete-account
-- Edge Function. When that function is not deployed (or fails), the member can
-- sign in again, re-upload photos and finish onboarding. `complete_onboarding`
-- then flips `onboarding_completed` back to true and writes a perfectly normal
-- profile *on top of the tombstone*, leaving every exclusion flag in place.
--
-- The result is the reported bug: an account that looks complete in the app,
-- keeps its photos and preferences, and is excluded from discovery, search and
-- likes forever, with no way for the member to repair it.
--
-- The trigger below revives the row at the moment the member finishes
-- onboarding again. It only ever acts on a row that is tombstoned AND has no
-- moderator reason, so suspensions and bans issued by moderation are never
-- lifted, and it never touches other accounts.
-- ===========================================================================

create or replace function public.revive_self_deleted_profile()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    -- A self-deletion is the only path that sets deleted_at while leaving
    -- suspended_reason empty. Onboarding completion is the member's explicit
    -- decision to be visible again, so the tombstone ends here.
    if new.deleted_at is not null
       and new.onboarding_completed
       and new.suspended_reason is null then
        new.deleted_at := null;
        new.is_suspended := false;
        new.discovery_paused := false;
        new.is_discoverable := true;

        insert into public.audit_events (actor_id, action, subject_type, subject_id, metadata)
        values (
            new.id,
            'account_revived',
            'profile',
            new.id,
            jsonb_build_object('reason', 'onboarding_completed_after_self_deletion')
        );
    end if;
    return new;
end;
$$;

drop trigger if exists profiles_revive_self_deleted on public.profiles;
create trigger profiles_revive_self_deleted
    before update on public.profiles
    for each row execute function public.revive_self_deleted_profile();

-- ---------------------------------------------------------------------------
-- Backfill: accounts that are already in the unreachable state.
--
-- Only rows that the member has *already* re-onboarded are touched: they carry
-- a display name, a birth date, at least one live photo and completed
-- onboarding, yet are still tombstoned. A deletion that was never followed by
-- onboarding stays a deletion.
-- ---------------------------------------------------------------------------
update public.profiles p
set deleted_at = null,
    is_suspended = false,
    discovery_paused = false,
    is_discoverable = true
where p.deleted_at is not null
  and p.suspended_reason is null
  and p.onboarding_completed
  and p.birth_date is not null
  and p.display_name is not null
  and btrim(p.display_name) <> ''
  and btrim(p.display_name) <> 'Deleted user'
  and exists (
      select 1 from public.profile_photos ph
      where ph.user_id = p.id and ph.deleted_at is null
  );

-- ---------------------------------------------------------------------------
-- Moderation queue visibility for the member.
--
-- Discovery requires an approved photograph, and approvals are performed by a
-- human moderator. Until this function existed the member had no way to know
-- that this was the reason they were invisible. The client uses it to explain
-- the state and to offer a refresh, instead of showing a working app that
-- silently excludes them.
-- ---------------------------------------------------------------------------
create or replace function public.my_discovery_status()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_profile public.profiles;
    v_pending integer;
    v_approved integer;
    v_live integer;
    v_reason text;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_profile from public.profiles where id = v_user;
    if not found then
        return jsonb_build_object('exists', false, 'discoverable', false, 'reason', 'no_profile');
    end if;

    select
        count(*) filter (where moderation_status = 'pending' and deleted_at is null),
        count(*) filter (where moderation_status = 'approved' and deleted_at is null),
        count(*) filter (where deleted_at is null)
    into v_pending, v_approved, v_live
    from public.profile_photos
    where user_id = v_user;

    v_reason := case
        when v_profile.deleted_at is not null then 'account_deleted'
        when v_profile.is_suspended then 'suspended'
        when not v_profile.onboarding_completed then 'onboarding_incomplete'
        when v_profile.discovery_paused then 'discovery_paused'
        when not v_profile.is_discoverable then 'hidden'
        when v_profile.photo_approved_count = 0 and v_pending > 0 then 'photos_pending'
        when v_profile.photo_approved_count = 0 then 'photo_required'
        else null
    end;

    return jsonb_build_object(
        'exists', true,
        'discoverable', v_reason is null,
        'reason', v_reason,
        'photos_live', v_live,
        'photos_pending', v_pending,
        'photos_approved', v_approved
    );
end;
$$;

revoke all on function public.my_discovery_status() from public, anon;
grant execute on function public.my_discovery_status() to authenticated;

notify pgrst, 'reload schema';
