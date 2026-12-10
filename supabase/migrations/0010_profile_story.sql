-- ---------------------------------------------------------------------------
-- 0010 · Optional profile story fields
--
-- Additive only: every column is nullable (or defaults to an empty array), so
-- existing members and rows are untouched and the app hides each section until
-- the member provides content. No fabricated data is created.
--
-- Exposed through public.public_profile_json, which both get_discovery_feed and
-- get_profile_by_id already use, so the client contract stays in one place.
-- ---------------------------------------------------------------------------

alter table public.profiles
    add column if not exists profession text,
    add column if not exists ideal_sunday text,
    add column if not exists relationship_goals text[] not null default '{}';

do $$
begin
    if not exists (
        select 1 from pg_constraint where conname = 'profiles_profession_len'
    ) then
        alter table public.profiles
            add constraint profiles_profession_len
            check (profession is null or char_length(profession) <= 60);
    end if;

    if not exists (
        select 1 from pg_constraint where conname = 'profiles_ideal_sunday_len'
    ) then
        alter table public.profiles
            add constraint profiles_ideal_sunday_len
            check (ideal_sunday is null or char_length(ideal_sunday) <= 300);
    end if;

    if not exists (
        select 1 from pg_constraint where conname = 'profiles_relationship_goals_len'
    ) then
        alter table public.profiles
            add constraint profiles_relationship_goals_len
            check (cardinality(relationship_goals) <= 8);
    end if;
end;
$$;

comment on column public.profiles.profession is
    'Optional member-provided occupation. Public through public_profile_json; hidden when null.';
comment on column public.profiles.ideal_sunday is
    'Optional short prompt answer shown under My Ideal Sunday. Hidden when blank.';
comment on column public.profiles.relationship_goals is
    'Optional relationship-intent chips chosen by the member. Empty means the section is not shown.';

-- Same signature and return contract as before, plus four additive keys.
create or replace function public.public_profile_json(
    p_target uuid,
    p_viewer uuid,
    p_shared_interests integer default 0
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
        'last_active_at', v_profile.last_active_at,
        'shared_interest_count', p_shared_interests,
        'photos', v_photos,
        'interests', v_interests
    );
end;
$$;
