-- ===========================================================================
-- MakeOut :: 20261212 :: v0.7.4
-- Incoming likes were unreadable.
--
-- `get_profile_likes` (rewritten in 20261208 to withhold locked identities)
-- selected the whole photo row as a composite:
--
--     (select ph from public.profile_photos ph ...) as photo
--
-- and then read it back as `c.photo.id` / `public.photo_json(c.photo)`. On the
-- deployed server that fails at execution time with
--
--     42P01  missing FROM-clause entry for table "photo"
--
-- so every call returned an error. The Likes tab and the Matches request list
-- therefore had no incoming requests to show: the request was persisted, the
-- push was queued, and the recipient could never see it.
--
-- This rewrite keeps the exact same contract, reveal rules, ordering and JSON
-- shape, but joins the primary approved photo with LATERAL and carries its
-- fields as plain columns, so no composite is dereferenced.
-- ===========================================================================

create or replace function public.get_profile_likes(p_limit integer default 30)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_free integer := public.app_config_int('likes_free_preview', 6);
    v_premium boolean;
    v_grants integer;
    v_rows jsonb;
    v_total integer;
    v_super integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select is_premium into v_premium from public.profiles where id = v_user;

    select coalesce(sum(units), 0) into v_grants
    from public.ad_reward_grants
    where user_id = v_user and placement = 'likes_rewarded'
      and consumed_at is not null and expires_at > now();

    with likers as (
        select
            s.swiper_id,
            s.created_at,
            row_number() over (order by s.created_at desc) as rn,
            exists (
                select 1 from public.swipes mine
                where mine.swiper_id = v_user and mine.target_id = s.swiper_id and mine.action = 'like'
            ) as mutual,
            exists (
                select 1 from public.heart_unlocks hu
                where hu.user_id = v_user and hu.target_user_id = s.swiper_id
                  and hu.feature_key = 'unlock_like'
            ) as unlocked,
            (
                select sle.created_at from public.super_like_events sle
                where sle.sender_user_id = s.swiper_id and sle.recipient_user_id = v_user
                order by sle.created_at desc limit 1
            ) as super_liked_at
        from public.swipes s
        where s.target_id = v_user
          and s.action = 'like'
          and not public.blocked_between(v_user, s.swiper_id)
          and not exists (
              select 1 from public.matches m
              where m.user_a = least(v_user, s.swiper_id) and m.user_b = greatest(v_user, s.swiper_id)
          )
    ), cards as (
        select
            l.swiper_id,
            l.created_at,
            l.mutual,
            l.unlocked,
            l.super_liked_at,
            coalesce(v_premium, false) or l.unlocked or l.rn <= v_free + v_grants as revealed,
            p.display_name,
            case
                when p.birth_date is null then null
                else extract(year from age(p.birth_date))::integer
            end as age,
            ph.id as photo_id,
            ph.variants as photo_variants,
            ph.caption as photo_caption,
            ph.position as photo_position,
            ph.is_primary as photo_is_primary,
            ph.width as photo_width,
            ph.height as photo_height,
            ph.blur_hash as photo_blur_hash,
            ph.moderation_status as photo_moderation_status
        from likers l
        join public.profiles p on p.id = l.swiper_id
        left join lateral (
            select
                p2.id, p2.variants, p2.caption, p2.position, p2.is_primary,
                p2.width, p2.height, p2.blur_hash, p2.moderation_status
            from public.profile_photos p2
            where p2.user_id = l.swiper_id
              and p2.moderation_status = 'approved'
              and p2.deleted_at is null
            order by p2.is_primary desc, p2.position
            limit 1
        ) ph on true
        where l.rn <= least(coalesce(p_limit, 30), 100)
    )
    select
        coalesce(jsonb_agg(jsonb_build_object(
            'user_id', c.swiper_id,
            'display_name', case when c.revealed then c.display_name else null end,
            'age', case when c.revealed then c.age else null end,
            'liked_at', c.created_at,
            'is_mutual', c.mutual,
            'is_super', c.super_liked_at is not null,
            'super_liked_at', c.super_liked_at,
            'is_unlocked', c.unlocked,
            'is_revealed', c.revealed,
            'photo', case
                when c.photo_id is null then null
                when c.revealed then jsonb_build_object(
                    'id', c.photo_id,
                    'variants', c.photo_variants,
                    'caption', c.photo_caption,
                    'position', c.photo_position,
                    'is_primary', c.photo_is_primary,
                    'width', c.photo_width,
                    'height', c.photo_height,
                    'blur_hash', c.photo_blur_hash,
                    'moderation_status', c.photo_moderation_status
                )
                else jsonb_build_object(
                    'id', c.photo_id,
                    'variants', jsonb_build_object('thumb', c.photo_variants ->> 'thumb'),
                    'caption', null,
                    'position', c.photo_position,
                    'is_primary', c.photo_is_primary,
                    'width', 0,
                    'height', 0,
                    'blur_hash', null,
                    'moderation_status', c.photo_moderation_status
                )
            end
        ) order by (c.super_liked_at is not null) desc, c.created_at desc), '[]'::jsonb),
        count(*),
        count(*) filter (where c.super_liked_at is not null)
    into v_rows, v_total, v_super
    from cards c;

    return jsonb_build_object(
        'likes', v_rows,
        'total', coalesce(v_total, 0),
        'super_like_total', coalesce(v_super, 0),
        'reveal_limit', v_free + v_grants
    );
end;
$$;

revoke all on function public.get_profile_likes(integer) from public, anon;
grant execute on function public.get_profile_likes(integer) to authenticated;

notify pgrst, 'reload schema';
