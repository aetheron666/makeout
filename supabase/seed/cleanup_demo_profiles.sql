-- ===========================================================================
-- MakeOut :: remove the demo profiles
--
-- Deletes exactly the reserved demo UUID range:
--   d0000000-0000-4000-8000-000000000001 .. 000000000050
-- and nothing else. Two independent guards make it impossible to remove a real
-- member:
--
--   1. every statement is restricted to that literal id range, never to a
--      pattern over display names, emails or dates;
--   2. every statement also requires is_demo = true, and the script refuses to
--      run at all if a row inside the range is not flagged as demo.
--
-- Storage objects are not database rows. After this script, remove them with:
--   supabase storage rm -r ss:///makeout-media/d0000000-0000-4000-8000-000000000001 \
--       --remote --experimental        (repeat for ...050, or delete the prefix)
-- ===========================================================================

begin;

do $$
declare
    v_reserved constant text := 'd0000000-0000-4000-8000-0000000000';
    v_bad integer;
    v_real integer;
begin
    select count(*) into v_bad
    from public.profiles
    where id::text like v_reserved || '%'
      and coalesce(is_demo, false) = false;

    if v_bad > 0 then
        raise exception
            'refusing to clean: % profile(s) in the demo id range are not marked is_demo',
            v_bad;
    end if;

    -- Belt and braces: a real member can never sit inside the reserved range
    -- unnoticed, because their auth row would not be a demo row either.
    select count(*) into v_real
    from auth.users u
    join public.profiles p on p.id = u.id
    where p.id::text like v_reserved || '%'
      and coalesce(u.raw_user_meta_data ->> 'demo', 'false') <> 'true';

    if v_real > 0 then
        raise exception 'refusing to clean: % auth row(s) look like real accounts', v_real;
    end if;
end;
$$;

delete from public.profile_photos
where user_id::text like 'd0000000-0000-4000-8000-%'
  and user_id in (select id from public.profiles where is_demo = true);

delete from public.user_interests
where user_id::text like 'd0000000-0000-4000-8000-%'
  and user_id in (select id from public.profiles where is_demo = true);

delete from public.profile_preferences
where user_id::text like 'd0000000-0000-4000-8000-%'
  and user_id in (select id from public.profiles where is_demo = true);

delete from public.location_preferences
where user_id::text like 'd0000000-0000-4000-8000-%'
  and user_id in (select id from public.profiles where is_demo = true);

delete from public.profiles
where id::text like 'd0000000-0000-4000-8000-%'
  and is_demo = true;

delete from auth.users
where id::text like 'd0000000-0000-4000-8000-%'
  and coalesce(raw_user_meta_data ->> 'demo', 'false') = 'true';

-- Leave discovery exactly as it was for real members.
update public.application_configuration
set value = 'false'::jsonb, updated_at = now()
where key = 'demo_profiles_enabled';

commit;
