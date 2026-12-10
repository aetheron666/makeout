-- =============================================================================
-- MakeOut v0.6.1 — Heart economy values, confirmed unlock, locked-like privacy
--
-- Incremental on top of 20261207 (v0.6.0). Nothing is dropped and no member
-- data is rewritten. The only value changes are the central feature catalogue's
-- reward and price, which every client reads instead of hardcoding.
-- =============================================================================

-- ---------------------------------------------------------------------------
-- 1. One verified rewarded video = 30 Hearts. One unlock = 10 Hearts.
--    These rows are the single source of truth: begin_heart_ad_session reads
--    reward_amount, unlock_liker_with_hearts reads heart_cost, and get_heart_
--    wallet publishes both to the app.
-- ---------------------------------------------------------------------------
insert into public.heart_features
    (feature_key, enabled, heart_cost, reward_amount, daily_limit, cooldown_seconds, description)
values
    ('rewarded_ad', true, 0, 30, 3, 0, 'Watch a rewarded video to earn 30 Hearts'),
    ('unlock_like', true, 10, 0, null, 0, 'Unlock one person who liked you for 10 Hearts')
on conflict (feature_key) do update
set reward_amount = excluded.reward_amount,
    heart_cost = excluded.heart_cost,
    daily_limit = excluded.daily_limit;

-- ---------------------------------------------------------------------------
-- 2. Idempotent unlock entry point
--
--    `unlock_liker_with_hearts` already performs the whole transaction: it
--    proves the liker is real, refuses blocked/already-unlocked targets, locks
--    the wallet, deducts exactly once and writes both the unlock row and the
--    ledger entry. This wrapper adds an advisory per-(viewer, liker) lock and
--    accepts the client's retry key, so a double tap or an HTTP replay resolves
--    to the same single charge.
--
--    The client's key is advisory: the authoritative idempotency key remains
--    `feature:unlock_like:<liker>` in heart_transactions, which makes a repeat
--    unlock a free no-op even if a retry arrives with a new client key.
-- ---------------------------------------------------------------------------
create or replace function public.unlock_incoming_like(
    p_liker uuid,
    p_idempotency_key text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_result jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if p_liker is null then
        return jsonb_build_object('ok', false, 'code', 'invalid_target');
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(v_user::text || ':' || p_liker::text || ':unlock', 0)
    );

    v_result := public.unlock_liker_with_hearts(p_liker);

    return v_result || jsonb_build_object(
        'idempotency_key', nullif(btrim(coalesce(p_idempotency_key, '')), '')
    );
end;
$$;

revoke all on function public.unlock_incoming_like(uuid, text) from public;
grant execute on function public.unlock_incoming_like(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 3. Locked likes must not ship the full profile
--
--    The blurred card is a presentation of a real person, not a full profile
--    hidden behind CSS-like blur. Until a like is revealed (free preview, ad
--    grant, premium or a paid unlock) the server now withholds the display name
--    and age, and returns only the small `thumb` variant of the primary photo.
--    The client still has something real to blur; it cannot recover the full
--    resolution image, captions or any other variant from this payload.
-- ---------------------------------------------------------------------------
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
            (
                select ph from public.profile_photos ph
                where ph.user_id = l.swiper_id
                  and ph.moderation_status = 'approved'
                  and ph.deleted_at is null
                order by ph.is_primary desc, ph.position
                limit 1
            ) as photo
        from likers l
        join public.profiles p on p.id = l.swiper_id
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
                when c.photo.id is null then null
                when c.revealed then public.photo_json(c.photo)
                else jsonb_build_object(
                    'id', c.photo.id,
                    'variants', jsonb_build_object('thumb', c.photo.variants ->> 'thumb'),
                    'caption', null,
                    'position', c.photo.position,
                    'is_primary', c.photo.is_primary,
                    'width', 0,
                    'height', 0,
                    'blur_hash', null,
                    'moderation_status', c.photo.moderation_status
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

-- ---------------------------------------------------------------------------
-- 4. The wallet must also be readable from Discover, where the counter lives.
--    No new grant is needed: get_heart_wallet is already executable by
--    authenticated members and stays the only balance source.
-- ---------------------------------------------------------------------------
