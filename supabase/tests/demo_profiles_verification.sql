-- Read-only verification of the demo-profile seed.
--
--   supabase db query --remote --read-only -f supabase/tests/demo_profiles_verification.sql
--
-- Prints one row with the counts that must hold after
-- supabase/seed/demo_profiles.sql has run. It never writes.

select jsonb_build_object(
    'demo_profiles', (
        select count(*) from public.profiles where is_demo = true
    ),
    'demo_discoverable', (
        select count(*) from public.profiles
        where is_demo = true and is_discoverable = true and is_suspended = false
    ),
    'demo_photos_approved', (
        select count(*) from public.profile_photos ph
        join public.profiles p on p.id = ph.user_id
        where p.is_demo = true and ph.moderation_status = 'approved'
          and ph.deleted_at is null
    ),
    'demo_profiles_with_two_photos', (
        select count(*) from (
            select p.id
            from public.profiles p
            join public.profile_photos ph on ph.user_id = p.id
            where p.is_demo = true and ph.moderation_status = 'approved'
            group by p.id
            having count(*) = 2
        ) t
    ),
    'demo_interests', (
        select count(*) from public.user_interests ui
        join public.profiles p on p.id = ui.user_id
        where p.is_demo = true
    ),
    'demo_swipes_sent', (
        select count(*) from public.swipes s
        join public.profiles p on p.id = s.swiper_id
        where p.is_demo = true
    ),
    'demo_swipes_received', (
        select count(*) from public.swipes s
        join public.profiles p on p.id = s.target_id
        where p.is_demo = true
    ),
    'demo_matches', (
        select count(*) from public.matches m
        join public.profiles p on p.id = m.user_a or p.id = m.user_b
        where p.is_demo = true
    ),
    'demo_profiles_enabled', (
        select value from public.application_configuration
        where key = 'demo_profiles_enabled'
    )
) as demo_seed_state;
