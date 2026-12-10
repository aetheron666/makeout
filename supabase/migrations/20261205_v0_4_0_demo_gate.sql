-- ===========================================================================
-- MakeOut :: 20261205 : v0.4.0 demo gate hardening
--
-- The discovery feed already hides is_demo profiles when
-- demo_profiles_enabled is false. This closes the two remaining paths:
--   * get_profile_by_id must not expose a demo profile;
--   * submit_swipe must not create a like/match against a hidden demo row.
--
-- media-read applies the same gate in its edge function.
-- ===========================================================================

create or replace function public.get_profile_by_id(p_user uuid)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_target public.profiles;
    v_liked_me boolean;
begin
    if v_me is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_user = v_me then return public.get_my_profile(); end if;
    if public.blocked_between(v_me, p_user) then
        raise exception 'blocked' using errcode = '42501';
    end if;

    select * into v_target from public.profiles where id = p_user and deleted_at is null;
    if not found then raise exception 'not_found' using errcode = 'P0002'; end if;

    -- Demo rows are invisible to ordinary members unless the server flag is on.
    if v_target.is_demo
       and public.app_config_text('demo_profiles_enabled', 'false') <> 'true' then
        raise exception 'not_found' using errcode = 'P0002';
    end if;

    select exists(
        select 1 from public.swipes s
        where s.swiper_id = p_user and s.target_id = v_me and s.action = 'like'
    ) into v_liked_me;

    if not (
        public.shares_match(v_me, p_user)
        or v_liked_me
        or (v_target.onboarding_completed and v_target.is_discoverable
            and not v_target.is_suspended and v_target.photo_approved_count > 0)
    ) then
        raise exception 'forbidden' using errcode = '42501';
    end if;

    return public.public_profile_json(p_user, v_me, (
        select count(*) from public.user_interests ui
        join public.user_interests mine on mine.interest_id = ui.interest_id
        where ui.user_id = p_user and mine.user_id = v_me
    ));
end;
$$;

revoke all on function public.get_profile_by_id(uuid) from public, anon;
grant execute on function public.get_profile_by_id(uuid) to authenticated;

-- Defence in depth: even a direct write to swipes cannot target a hidden demo
-- profile. Real members are unaffected.
create or replace function public.guard_demo_swipe()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    if public.app_config_text('demo_profiles_enabled', 'false') <> 'true'
       and exists (
           select 1 from public.profiles p
           where p.id = new.target_id and p.is_demo
       ) then
        raise exception 'profile_unavailable' using errcode = 'P0002';
    end if;

    return new;
end;
$$;

drop trigger if exists swipes_guard_demo on public.swipes;
create trigger swipes_guard_demo
before insert or update of target_id on public.swipes
for each row execute function public.guard_demo_swipe();

notify pgrst, 'reload schema';
