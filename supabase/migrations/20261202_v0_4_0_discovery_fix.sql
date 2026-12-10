-- ===========================================================================
-- MakeOut :: 20261202 : v0.4.0 discovery repair
--
-- Root cause of "function public.public_profile_json(uuid, uuid, bigint) does
-- not exist":
--
--   * public_profile_json declared its third argument as `integer`;
--   * every call site passes `count(*)`, which is `bigint`;
--   * PostgreSQL does not implicitly narrow bigint -> integer for function
--     resolution, so PostgREST could not find the overload.
--
-- The function was never missing: the signature was wrong. This migration
-- drops the integer overload and recreates the function with `bigint`, which
-- accepts both literal integers and count(*) results.
--
-- It also introduces the demo-profile gate. Synthetic profiles are only ever
-- visible when the server flag `demo_profiles_enabled` is exactly "true"; the
-- default is false so ordinary production discovery stays honest.
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- Demo markers (additive; existing rows default to false/null)
-- ---------------------------------------------------------------------------
alter table public.profiles
    add column if not exists is_demo boolean not null default false,
    add column if not exists demo_seed_version text;

create index if not exists profiles_demo_idx
    on public.profiles (id) where is_demo;

comment on column public.profiles.is_demo is
    'Synthetic profile created by the demo seed. Never a real member.';
comment on column public.profiles.demo_seed_version is
    'Seed bundle that created this demo profile, for idempotent refresh/cleanup.';

insert into public.application_configuration (key, value, description) values
    ('demo_profiles_enabled', 'false'::jsonb,
     'When true, discovery may include is_demo profiles. Off by default.')
on conflict (key) do nothing;

-- ---------------------------------------------------------------------------
-- Correct the overload. The old integer signature must be dropped: PostgreSQL
-- cannot change argument types with CREATE OR REPLACE.
-- ---------------------------------------------------------------------------
drop function if exists public.public_profile_json(uuid, uuid, integer);

create or replace function public.public_profile_json(
    p_target uuid,
    p_viewer uuid,
    p_shared_interests bigint default 0
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_profile public.profiles;
    v_distance double precision;
    v_photos jsonb;
    v_interests jsonb;
begin
    select * into v_profile from public.profiles where id = p_target and deleted_at is null;
    if not found then
        return null;
    end if;

    if v_profile.last_lat is not null and v_profile.last_lng is not null then
        select public.distance_km(v.last_lat, v.last_lng, v_profile.last_lat, v_profile.last_lng)
        into v_distance
        from public.profiles v
        where v.id = p_viewer and v.last_lat is not null;
        if v_distance is not null then
            v_distance := round((v_distance / 0.5)::numeric, 0)::double precision * 0.5;
        end if;
    end if;

    select coalesce(jsonb_agg(public.photo_json(p) order by p.position, p.created_at), '[]'::jsonb)
    into v_photos
    from public.profile_photos p
    where p.user_id = p_target
      and p.deleted_at is null
      and p.moderation_status = 'approved';

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', i.id,
        'slug', i.slug,
        'name', i.name,
        'emoji', i.emoji,
        'category_slug', c.slug,
        'category_name', c.name
    ) order by c.sort_order, i.sort_order), '[]'::jsonb)
    into v_interests
    from public.user_interests ui
    join public.interests i on i.id = ui.interest_id
    join public.interest_categories c on c.id = i.category_id
    where ui.user_id = p_target;

    return jsonb_build_object(
        'id', v_profile.id,
        'display_name', v_profile.display_name,
        'age', case when v_profile.birth_date is null then null
                    else extract(year from age(v_profile.birth_date))::integer end,
        'distance_km', v_distance,
        'city', v_profile.city,
        'bio', v_profile.bio,
        'gender', v_profile.gender,
        'height_cm', case when v_profile.show_height then v_profile.height_cm else null end,
        'marital_status', case when v_profile.show_marital_status then v_profile.marital_status else null end,
        'zodiac', v_profile.zodiac,
        'intent', v_profile.intent,
        'profession', nullif(v_profile.profession, ''),
        'ideal_sunday', nullif(v_profile.ideal_sunday, ''),
        'relationship_goals', coalesce(to_jsonb(v_profile.relationship_goals), '[]'::jsonb),
        'is_premium', v_profile.is_premium,
        'is_verified', v_profile.is_verified,
        'is_demo', v_profile.is_demo,
        'last_active_at', v_profile.last_active_at,
        'shared_interest_count', p_shared_interests,
        'photos', v_photos,
        'interests', v_interests
    );
end;
$$;

-- Same contract as before; demo rows are opt-in server-side.
create or replace function public.get_discovery_feed(
    p_mode text default 'for_you',
    p_limit integer default 20,
    p_cursor text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_prefs public.profile_preferences;
    v_me public.profiles;
    v_limit integer := least(greatest(coalesce(p_limit, 20), 1), 40);
    v_cursor_score double precision;
    v_cursor_id uuid;
    v_rows jsonb;
    v_next text;
    v_show_demo boolean := public.app_config_text('demo_profiles_enabled', 'false') = 'true';
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_me from public.profiles where id = v_user;
    select * into v_prefs from public.profile_preferences where user_id = v_user;

    if v_prefs.user_id is null then
        insert into public.profile_preferences (user_id) values (v_user) returning * into v_prefs;
    end if;

    if p_cursor is not null and position(':' in p_cursor) > 0 then
        v_cursor_score := split_part(p_cursor, ':', 1)::double precision;
        v_cursor_id := split_part(p_cursor, ':', 2)::uuid;
    end if;

    with candidates as (
        select
            p.id,
            p.last_active_at,
            (
                coalesce((
                    select count(*) from public.user_interests ui
                    join public.user_interests mine on mine.interest_id = ui.interest_id
                    where ui.user_id = p.id and mine.user_id = v_user
                ), 0) * 3.0
                + case when p.is_verified then 1.5 else 0 end
                + case when p.photo_approved_count >= 3 then 1.0 else 0 end
                + case when p.last_active_at > now() - interval '1 day' then 2.5
                       when p.last_active_at > now() - interval '7 days' then 1.0
                       else 0 end
                + case
                    when v_me.last_lat is null or p.last_lat is null then 0
                    when public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng) <= 5 then 2.0
                    when public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng) <= 25 then 1.0
                    else 0
                  end
            )::double precision
            + case when p.is_premium then 0.5 else 0 end as score,
            case
                when v_me.last_lat is null or p.last_lat is null then null
                when p_mode = 'nearby' then public.distance_km(v_me.last_lat, v_me.last_lng, p.last_lat, p.last_lng)
                else null
            end as distance
        from public.profiles p
        where p.id <> v_user
          and p.deleted_at is null
          and p.onboarding_completed
          and p.is_discoverable
          and not p.discovery_paused
          and not p.is_suspended
          and p.photo_approved_count > 0
          and p.birth_date is not null
          and p.birth_date <= (current_date - interval '18 years')
          and extract(year from age(p.birth_date)) between v_prefs.min_age and v_prefs.max_age
          and (cardinality(v_prefs.discover_genders) = 0 or p.gender = any (v_prefs.discover_genders))
          and (p.intent = 'both' or v_prefs.intent = 'both' or p.intent = v_prefs.intent)
          and (v_show_demo or not p.is_demo)
          and not public.blocked_between(v_user, p.id)
          and not exists (
              select 1 from public.swipes s
              where s.swiper_id = v_user and s.target_id = p.id
                and (s.action = 'like' or not v_prefs.rediscover_passed)
          )
          and not exists (
              select 1 from public.matches m
              where m.user_a = least(v_user, p.id) and m.user_b = greatest(v_user, p.id)
          )
    ), filtered as (
        select * from candidates
        where (p_mode <> 'nearby' or distance is null or distance <= v_prefs.max_distance_km)
    ), paged as (
        select * from filtered
        where v_cursor_score is null
           or (score, id) < (v_cursor_score, v_cursor_id)
        order by score desc, id desc
        limit v_limit + 1
    )
    select coalesce(jsonb_agg(public.public_profile_json(id, v_user, (
        select count(*) from public.user_interests ui
        join public.user_interests mine on mine.interest_id = ui.interest_id
        where ui.user_id = paged.id and mine.user_id = v_user
    )) order by score desc, id desc), '[]'::jsonb)
    into v_rows
    from paged;

    if jsonb_array_length(v_rows) > v_limit then
        v_rows := (select jsonb_agg(elem order by ord)
                   from jsonb_array_elements(v_rows) with ordinality as t(elem, ord)
                   where ord <= v_limit);
        select concat(
            (select round(score::numeric, 4) from paged order by score desc, id desc offset v_limit - 1 limit 1),
            ':',
            (select id from paged order by score desc, id desc offset v_limit - 1 limit 1)
        ) into v_next;
    end if;

    return jsonb_build_object('profiles', v_rows, 'next_cursor', v_next);
end;
$$;

revoke all on function public.public_profile_json(uuid, uuid, bigint) from public, anon;
grant execute on function public.public_profile_json(uuid, uuid, bigint) to authenticated;

revoke all on function public.get_discovery_feed(text, integer, text) from public, anon;
grant execute on function public.get_discovery_feed(text, integer, text) to authenticated;

-- PostgREST caches function signatures. Make the new overload visible now.
notify pgrst, 'reload schema';
