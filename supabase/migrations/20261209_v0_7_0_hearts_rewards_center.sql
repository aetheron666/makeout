-- =============================================================================
-- MakeOut v0.7.0 — Hearts Rewards Center
--
-- Incremental on top of 20261208 (v0.6.1). Nothing is dropped except the old
-- transaction-type CHECK, which is widened and normalised. The single wallet
-- (heart_wallets) and its append-only ledger (heart_transactions) remain the
-- only balance in the product; every value below is credited or debited by a
-- `security definer` function, never by the Android client.
--
-- Adds:
--   1. Canonical ledger transaction types for rewards, purchases and spends.
--   2. One-time 7-day signup reward track (50 + 20×6 = 170 Hearts).
--   3. Heart store catalogue (five consumable Play Billing products).
--   4. Google Play purchase ledger + idempotent credit/revoke functions.
--   5. Rewarded-ad sessions that are explicitly tagged with an environment, so
--      a development SSV callback can never credit a production wallet unless
--      the member is explicitly enrolled as a development tester.
-- =============================================================================

-- ---------------------------------------------------------------------------
-- 1. Ledger transaction types
--
--    Old rows are rewritten to the canonical names and a BEFORE INSERT trigger
--    maps the legacy names still emitted by older functions. That keeps every
--    existing writer working without editing it, while every new row (and the
--    UI history) speaks one vocabulary.
-- ---------------------------------------------------------------------------
create or replace function public.normalize_heart_transaction_type()
returns trigger
language plpgsql
as $$
begin
    new.transaction_type := case new.transaction_type
        when 'ad_reward'   then 'rewarded_ad_credit'
        when 'unlock'      then 'incoming_like_unlock'
        when 'admin_grant' then 'admin_adjustment'
        else new.transaction_type
    end;
    return new;
end;
$$;

update public.heart_transactions
set transaction_type = case transaction_type
    when 'ad_reward'   then 'rewarded_ad_credit'
    when 'unlock'      then 'incoming_like_unlock'
    when 'admin_grant' then 'admin_adjustment'
    else transaction_type
end
where transaction_type in ('ad_reward', 'unlock', 'admin_grant');

drop trigger if exists heart_tx_normalize on public.heart_transactions;
create trigger heart_tx_normalize
before insert on public.heart_transactions
for each row execute function public.normalize_heart_transaction_type();

alter table public.heart_transactions
    drop constraint if exists heart_tx_type_valid;
alter table public.heart_transactions
    add constraint heart_tx_type_valid check (
        transaction_type in (
            'daily_signup_reward',
            'rewarded_ad_credit',
            'purchase_credit',
            'incoming_like_unlock',
            'profile_boost_spend',
            'admin_adjustment',
            'refund',
            'adjustment'
        )
    );

-- ---------------------------------------------------------------------------
-- 2. Seven-day signup reward track
--
--    One track per account, forever. Server time decides availability; a missed
--    day pauses progression (the next claim waits for the next 24h window) and
--    never resets claimed days. `completed_at` is terminal.
-- ---------------------------------------------------------------------------
create table if not exists public.daily_reward_schedule (
    day integer primary key check (day between 1 and 7),
    hearts integer not null check (hearts > 0)
);

insert into public.daily_reward_schedule (day, hearts)
values (1, 50), (2, 20), (3, 20), (4, 20), (5, 20), (6, 20), (7, 20)
on conflict (day) do update set hearts = excluded.hearts;

create table if not exists public.daily_reward_progress (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    -- 0..7: how many rewards have been claimed.
    current_day integer not null default 0 check (current_day between 0 and 7),
    track_started_at timestamptz not null default now(),
    last_claimed_at timestamptz,
    completed_at timestamptz,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.daily_reward_claims (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    day integer not null check (day between 1 and 7),
    hearts integer not null check (hearts > 0),
    transaction_id uuid references public.heart_transactions (id) on delete set null,
    claimed_at timestamptz not null default now(),
    constraint daily_reward_claim_once unique (user_id, day)
);

create index if not exists daily_reward_claim_user_idx
    on public.daily_reward_claims (user_id, claimed_at desc);

alter table public.daily_reward_schedule enable row level security;
alter table public.daily_reward_progress enable row level security;
alter table public.daily_reward_claims enable row level security;

drop policy if exists daily_reward_schedule_read on public.daily_reward_schedule;
create policy daily_reward_schedule_read on public.daily_reward_schedule
    for select to authenticated using (true);

drop policy if exists daily_reward_progress_read on public.daily_reward_progress;
create policy daily_reward_progress_read on public.daily_reward_progress
    for select to authenticated using (user_id = auth.uid());

drop policy if exists daily_reward_claims_read on public.daily_reward_claims;
create policy daily_reward_claims_read on public.daily_reward_claims
    for select to authenticated using (user_id = auth.uid());

/**
 * Eligible = the account completed onboarding and is not suspended/deleted.
 * Auth itself (Google / email OTP) is already proven by `auth.uid()`.
 */
create or replace function public.heart_reward_eligible(p_user uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.profiles p
        where p.id = p_user
          and p.onboarding_completed
          and not p.is_suspended
          and p.deleted_at is null
    );
$$;

create or replace function public.get_daily_reward_status()
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_progress public.daily_reward_progress;
    v_eligible boolean;
    v_next timestamptz;
    v_claimed integer;
    v_total integer;
    v_days jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    v_eligible := public.heart_reward_eligible(v_user);

    select * into v_progress from public.daily_reward_progress where user_id = v_user;
    v_claimed := coalesce(v_progress.current_day, 0);
    v_next := case
        when v_progress.completed_at is not null then null
        when v_progress.last_claimed_at is null then null
        else v_progress.last_claimed_at + interval '24 hours'
    end;

    select coalesce(sum(hearts), 0) into v_total
    from public.daily_reward_schedule;

    select coalesce(jsonb_agg(jsonb_build_object(
        'day', s.day,
        'hearts', s.hearts,
        'state', case
            when c.id is not null then 'claimed'
            when v_progress.completed_at is not null then 'completed'
            when not v_eligible then 'upcoming'
            when s.day = v_claimed + 1 and (v_next is null or now() >= v_next) then 'available'
            else 'upcoming'
        end,
        'claimed_at', c.claimed_at
    ) order by s.day), '[]'::jsonb)
    into v_days
    from public.daily_reward_schedule s
    left join public.daily_reward_claims c
        on c.user_id = v_user and c.day = s.day;

    return jsonb_build_object(
        'eligible', v_eligible,
        'reason', case when v_eligible then null else 'Complete your profile to start earning welcome Hearts.' end,
        'current_day', v_claimed,
        'track_started_at', v_progress.track_started_at,
        'last_claimed_at', v_progress.last_claimed_at,
        'next_available_at', v_next,
        'completed', v_progress.completed_at is not null,
        'completed_at', v_progress.completed_at,
        'claimed_hearts', (
            select coalesce(sum(hearts), 0) from public.daily_reward_claims where user_id = v_user
        ),
        'total_hearts', v_total,
        'days', v_days
    );
end;
$$;

/**
 * Claims exactly the next reward in the track.
 *
 * Protected by:
 *   * a per-member advisory lock (concurrent taps serialise),
 *   * `daily_reward_claims (user_id, day)` UNIQUE (no day twice),
 *   * `heart_transactions (user_id, idempotency_key)` UNIQUE ('daily:day:N'),
 *   * the wallet row locked FOR UPDATE before the balance moves.
 *
 * The client sends no amount: the function reads `daily_reward_schedule`.
 */
create or replace function public.claim_daily_signup_reward()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_progress public.daily_reward_progress;
    v_day integer;
    v_hearts integer;
    v_next timestamptz;
    v_wallet public.heart_wallets;
    v_new_balance integer;
    v_claim_id uuid;
    v_tx_id uuid;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;
    if not public.heart_reward_eligible(v_user) then
        return jsonb_build_object('ok', false, 'code', 'not_eligible');
    end if;

    perform pg_advisory_xact_lock(hashtextextended(v_user::text || ':daily_reward', 0));

    insert into public.daily_reward_progress (user_id)
    values (v_user)
    on conflict (user_id) do nothing;

    select * into v_progress
    from public.daily_reward_progress
    where user_id = v_user
    for update;

    if v_progress.completed_at is not null or v_progress.current_day >= 7 then
        return jsonb_build_object(
            'ok', false, 'code', 'completed',
            'current_day', v_progress.current_day,
            'completed_at', v_progress.completed_at
        );
    end if;

    v_day := v_progress.current_day + 1;

    if v_progress.last_claimed_at is not null
       and now() < v_progress.last_claimed_at + interval '24 hours' then
        return jsonb_build_object(
            'ok', false,
            'code', 'too_early',
            'current_day', v_progress.current_day,
            'next_available_at', v_progress.last_claimed_at + interval '24 hours'
        );
    end if;

    select hearts into v_hearts from public.daily_reward_schedule where day = v_day;
    if v_hearts is null then
        return jsonb_build_object('ok', false, 'code', 'schedule_missing');
    end if;

    insert into public.daily_reward_claims (user_id, day, hearts)
    values (v_user, v_day, v_hearts)
    on conflict (user_id, day) do nothing
    returning id into v_claim_id;

    -- A racing request already claimed this day: answer with its state, not a
    -- second credit.
    if v_claim_id is null then
        select * into v_progress from public.daily_reward_progress where user_id = v_user;
        select balance into v_new_balance from public.heart_wallets where user_id = v_user;
        return jsonb_build_object(
            'ok', true, 'duplicate', true,
            'day', v_progress.current_day,
            'balance', coalesce(v_new_balance, 0)
        );
    end if;

    perform public.ensure_heart_wallet(v_user);
    select * into v_wallet from public.heart_wallets where user_id = v_user for update;
    v_new_balance := v_wallet.balance + v_hearts;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_earned = lifetime_earned + v_hearts,
        updated_at = now()
    where user_id = v_user;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        v_user, 'daily_signup_reward', v_hearts, v_new_balance,
        'daily_reward', v_day::text,
        'daily:day:' || v_day::text,
        format('Welcome reward — Day %s (+%s Hearts)', v_day, v_hearts)
    )
    returning id into v_tx_id;

    update public.daily_reward_claims
    set transaction_id = v_tx_id
    where id = v_claim_id;

    v_next := case when v_day >= 7 then null else now() + interval '24 hours' end;

    update public.daily_reward_progress
    set current_day = v_day,
        last_claimed_at = now(),
        completed_at = case when v_day >= 7 then now() else null end,
        updated_at = now()
    where user_id = v_user;

    return jsonb_build_object(
        'ok', true,
        'duplicate', false,
        'day', v_day,
        'hearts', v_hearts,
        'balance', v_new_balance,
        'next_available_at', v_next,
        'completed', v_day >= 7
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 3. Heart store catalogue
--
--    `hearts` and `product_id` are authoritative. No display price lives here:
--    the card price must come from Google Play's ProductDetails. The target
--    columns exist only for the owner's Play Console setup checklist.
-- ---------------------------------------------------------------------------
create table if not exists public.heart_store_products (
    product_id text primary key,
    hearts integer not null check (hearts > 0),
    title text not null,
    badge text,
    sort_order integer not null default 0,
    enabled boolean not null default true,
    target_price_minor integer,
    target_currency text not null default 'INR',
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

insert into public.heart_store_products
    (product_id, hearts, title, badge, sort_order, target_price_minor, target_currency)
values
    ('makeout_hearts_300',  300,  '300 Hearts',  null, 1, 5000,  'INR'),
    ('makeout_hearts_650',  650,  '650 Hearts',  null, 2, 8900,  'INR'),
    ('makeout_hearts_999',  999,  '999 Hearts',  null, 3, 25000, 'INR'),
    ('makeout_hearts_2000', 2000, '2,000 Hearts', null, 4, 49900, 'INR'),
    ('makeout_hearts_5000', 5000, '5,000 Hearts', null, 5, 99900, 'INR')
on conflict (product_id) do update
set hearts = excluded.hearts,
    title = excluded.title,
    sort_order = excluded.sort_order,
    target_price_minor = excluded.target_price_minor,
    target_currency = excluded.target_currency;

alter table public.heart_store_products enable row level security;

drop policy if exists heart_store_products_read on public.heart_store_products;
create policy heart_store_products_read on public.heart_store_products
    for select to authenticated using (enabled);

create or replace function public.get_heart_store_products()
returns jsonb
language sql
stable
security definer
set search_path = public
as $$
    select coalesce(jsonb_agg(jsonb_build_object(
        'product_id', p.product_id,
        'hearts', p.hearts,
        'title', p.title,
        'badge', p.badge,
        'sort_order', p.sort_order
    ) order by p.sort_order), '[]'::jsonb)
    from public.heart_store_products p
    where p.enabled;
$$;

-- ---------------------------------------------------------------------------
-- 4. Google Play purchases
--
--    The Android client submits the purchase token to the `verify-heart-purchase`
--    edge function, which validates it with the Google Play Developer API using
--    a service account. Only that function (service_role) may call the credit
--    RPC below. A token is credited at most once, ever.
-- ---------------------------------------------------------------------------
create table if not exists public.heart_purchases (
    id uuid primary key default gen_random_uuid(),
    user_id uuid not null references public.profiles (id) on delete cascade,
    product_id text not null references public.heart_store_products (product_id),
    purchase_token text not null unique,
    order_id text,
    hearts integer not null check (hearts > 0),
    quantity integer not null default 1 check (quantity > 0),
    amount_micros bigint,
    currency text,
    purchase_state text not null default 'pending',
    status text not null default 'pending'
        check (status in ('pending', 'credited', 'revoked', 'failed')),
    environment text not null default 'production'
        check (environment in ('production', 'development')),
    transaction_id uuid references public.heart_transactions (id) on delete set null,
    raw jsonb,
    created_at timestamptz not null default now(),
    verified_at timestamptz,
    credited_at timestamptz,
    revoked_at timestamptz
);

create index if not exists heart_purchases_user_idx
    on public.heart_purchases (user_id, created_at desc);

alter table public.heart_purchases enable row level security;

drop policy if exists heart_purchases_read on public.heart_purchases;
create policy heart_purchases_read on public.heart_purchases
    for select to authenticated using (user_id = auth.uid());

create or replace function public.credit_heart_purchase(
    p_user uuid,
    p_product_id text,
    p_purchase_token text,
    p_order_id text default null,
    p_quantity integer default 1,
    p_environment text default 'production',
    p_payload jsonb default '{}'::jsonb
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_product public.heart_store_products;
    v_purchase public.heart_purchases;
    v_wallet public.heart_wallets;
    v_hearts integer;
    v_new_balance integer;
    v_tx_id uuid;
begin
    if p_user is null or p_purchase_token is null or btrim(p_purchase_token) = '' then
        raise exception 'invalid_purchase_payload' using errcode = '22023';
    end if;
    if coalesce(p_quantity, 1) <> 1 then
        -- Every MakeOut Heart SKU is a single-consumable product.
        return jsonb_build_object('ok', false, 'code', 'invalid_quantity');
    end if;
    if p_environment not in ('production', 'development') then
        return jsonb_build_object('ok', false, 'code', 'invalid_environment');
    end if;

    select * into v_product
    from public.heart_store_products
    where product_id = p_product_id and enabled;
    if not found then
        return jsonb_build_object('ok', false, 'code', 'unknown_product');
    end if;

    perform pg_advisory_xact_lock(hashtextextended(p_purchase_token, 0));

    select * into v_purchase
    from public.heart_purchases
    where purchase_token = p_purchase_token
    for update;

    -- Ownership is checked before idempotency: a token that belongs to another
    -- account must never answer `ok` (the caller would otherwise learn that
    -- account's balance and the edge function would consume a foreign token).
    if found and v_purchase.user_id <> p_user then
        return jsonb_build_object('ok', false, 'code', 'purchase_owned_by_another_account');
    end if;
    if found and v_purchase.status = 'credited' then
        select balance into v_new_balance from public.heart_wallets where user_id = v_purchase.user_id;
        return jsonb_build_object(
            'ok', true, 'duplicate', true,
            'hearts', v_purchase.hearts,
            'balance', coalesce(v_new_balance, 0)
        );
    end if;
    if found and v_purchase.status = 'revoked' then
        return jsonb_build_object('ok', false, 'code', 'purchase_revoked');
    end if;

    v_hearts := v_product.hearts;

    insert into public.heart_purchases (
        user_id, product_id, purchase_token, order_id, hearts, quantity,
        purchase_state, status, environment, raw
    ) values (
        p_user, p_product_id, p_purchase_token, p_order_id, v_hearts, 1,
        'purchased', 'pending', p_environment, p_payload
    )
    on conflict (purchase_token) do update
    set order_id = coalesce(excluded.order_id, public.heart_purchases.order_id),
        raw = excluded.raw,
        status = case
            when public.heart_purchases.status = 'credited' then 'credited'
            else 'pending'
        end
    returning * into v_purchase;

    perform public.ensure_heart_wallet(p_user);
    select * into v_wallet from public.heart_wallets where user_id = p_user for update;
    v_new_balance := v_wallet.balance + v_hearts;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_earned = lifetime_earned + v_hearts,
        updated_at = now()
    where user_id = p_user;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        p_user, 'purchase_credit', v_hearts, v_new_balance,
        'play_purchase', p_purchase_token,
        'purchase:' || p_purchase_token,
        format('Purchased %s Hearts', v_hearts)
    )
    on conflict (user_id, idempotency_key) do nothing
    returning id into v_tx_id;

    update public.heart_purchases
    set status = 'credited',
        transaction_id = v_tx_id,
        verified_at = now(),
        credited_at = now()
    where id = v_purchase.id;

    return jsonb_build_object(
        'ok', true,
        'duplicate', v_tx_id is null,
        'hearts', v_hearts,
        'balance', v_new_balance
    );
end;
$$;

/** Refund / revocation (RTDN or manual). Never drives the balance negative. */
create or replace function public.revoke_heart_purchase(
    p_purchase_token text,
    p_reason text default null
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_purchase public.heart_purchases;
    v_wallet public.heart_wallets;
    v_deduct integer;
    v_new_balance integer;
begin
    select * into v_purchase
    from public.heart_purchases
    where purchase_token = p_purchase_token
    for update;

    if not found then
        return jsonb_build_object('ok', false, 'code', 'unknown_purchase');
    end if;
    if v_purchase.status = 'revoked' then
        return jsonb_build_object('ok', true, 'duplicate', true);
    end if;
    if v_purchase.status <> 'credited' then
        update public.heart_purchases set status = 'failed', revoked_at = now()
        where id = v_purchase.id;
        return jsonb_build_object('ok', true, 'credited', false);
    end if;

    select * into v_wallet from public.heart_wallets
    where user_id = v_purchase.user_id for update;

    v_deduct := least(v_wallet.balance, v_purchase.hearts);
    v_new_balance := v_wallet.balance - v_deduct;

    update public.heart_wallets
    set balance = v_new_balance,
        updated_at = now()
    where user_id = v_purchase.user_id;

    if v_deduct > 0 then
        insert into public.heart_transactions (
            user_id, transaction_type, amount, balance_after,
            reference_type, reference_id, idempotency_key, description
        ) values (
            v_purchase.user_id, 'refund', -v_deduct, v_new_balance,
            'play_purchase', p_purchase_token,
            'revoke:' || p_purchase_token,
            coalesce(p_reason, 'Purchase refunded')
        )
        on conflict (user_id, idempotency_key) do nothing;
    end if;

    update public.heart_purchases
    set status = 'revoked', revoked_at = now()
    where id = v_purchase.id;

    return jsonb_build_object('ok', true, 'deducted', v_deduct, 'balance', v_new_balance);
end;
$$;

-- ---------------------------------------------------------------------------
-- 5. Rewarded-ad environment separation
--
--    Sessions carry the environment they were opened in. A development SSV
--    callback may only credit members explicitly enrolled in heart_dev_testers,
--    so a test ad unit can never top up a production wallet.
-- ---------------------------------------------------------------------------
create table if not exists public.heart_dev_testers (
    user_id uuid primary key references public.profiles (id) on delete cascade,
    note text,
    created_at timestamptz not null default now()
);
alter table public.heart_dev_testers enable row level security;
-- No policy: owner/service-role only. Members must not enrol themselves.

alter table public.reward_ad_sessions
    add column if not exists environment text not null default 'production';

create or replace function public.create_rewarded_ad_session(p_ad_unit_id text default null)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_feature public.heart_features;
    v_nonce text := replace(gen_random_uuid()::text, '-', '');
    v_earned_today integer;
    v_today date := (now() at time zone 'utc')::date;
    v_open integer;
    v_rewards_today integer;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    select * into v_feature from public.heart_features where feature_key = 'rewarded_ad';
    if not found or not v_feature.enabled or v_feature.reward_amount <= 0 then
        return jsonb_build_object('ok', false, 'code', 'rewards_disabled');
    end if;

    select coalesce(sum(amount), 0) into v_earned_today
    from public.heart_transactions
    where user_id = v_user
      and transaction_type = 'rewarded_ad_credit'
      and created_at >= v_today::timestamptz;

    if v_feature.daily_limit is not null
       and v_earned_today >= v_feature.daily_limit * v_feature.reward_amount then
        return jsonb_build_object(
            'ok', false, 'code', 'daily_limit_reached',
            'daily_limit', v_feature.daily_limit,
            'next_available_at', v_today::timestamptz + interval '1 day'
        );
    end if;

    update public.reward_ad_sessions
    set status = 'expired'
    where user_id = v_user and status = 'created' and created_at < now() - interval '30 minutes';

    select count(*) into v_open
    from public.reward_ad_sessions
    where user_id = v_user and status = 'created' and created_at > now() - interval '10 minutes';
    if v_open >= 3 then
        return jsonb_build_object('ok', false, 'code', 'too_many_open_sessions');
    end if;

    select count(*) into v_rewards_today
    from public.heart_transactions
    where user_id = v_user
      and transaction_type = 'rewarded_ad_credit'
      and created_at >= v_today::timestamptz;

    insert into public.reward_ad_sessions
        (user_id, provider, ad_unit_id, nonce, reward_amount, environment)
    values (
        v_user, 'admob', p_ad_unit_id, v_nonce, v_feature.reward_amount,
        coalesce(public.app_config_text('admob_environment', 'production'), 'production')
    );

    return jsonb_build_object(
        'ok', true,
        'nonce', v_nonce,
        'reward_amount', v_feature.reward_amount,
        'daily_limit', v_feature.daily_limit,
        'rewards_today', v_rewards_today
    );
end;
$$;

/** Backwards-compatible alias kept for older clients. */
create or replace function public.begin_heart_ad_session(p_ad_unit_id text default null)
returns jsonb
language sql
security definer
set search_path = public
as $$ select public.create_rewarded_ad_session(p_ad_unit_id); $$;

create or replace function public.credit_verified_heart_reward(
    p_nonce text,
    p_transaction_id text,
    p_reward_amount integer,
    p_ad_unit_id text default null,
    p_payload jsonb default '{}'::jsonb,
    p_environment text default 'production'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_session public.reward_ad_sessions;
    v_wallet public.heart_wallets;
    v_amount integer;
    v_new_balance integer;
    v_tx_id uuid;
begin
    if p_nonce is null or p_transaction_id is null then
        raise exception 'invalid_ssv_payload' using errcode = '22023';
    end if;

    select * into v_session
    from public.reward_ad_sessions
    where nonce = p_nonce and provider = 'admob'
    for update;

    if not found then
        return jsonb_build_object('ok', false, 'code', 'unknown_nonce');
    end if;

    if p_environment = 'development'
       and not exists (select 1 from public.heart_dev_testers where user_id = v_session.user_id) then
        update public.reward_ad_sessions set status = 'rejected' where id = v_session.id;
        return jsonb_build_object('ok', false, 'code', 'development_reward_not_allowed');
    end if;

    if v_session.status = 'verified' then
        return jsonb_build_object('ok', true, 'duplicate', true, 'balance', null);
    end if;
    if v_session.status <> 'created' then
        return jsonb_build_object('ok', false, 'code', 'session_' || v_session.status);
    end if;

    v_amount := v_session.reward_amount;
    if p_reward_amount is not null and p_reward_amount <> v_amount then
        update public.reward_ad_sessions set status = 'rejected' where id = v_session.id;
        return jsonb_build_object('ok', false, 'code', 'reward_mismatch');
    end if;

    insert into public.rewarded_ad_events (
        user_id, placement, provider, ad_unit, claim_token, transaction_id,
        state, reward_units, reward_kind, heart_amount, ssv_payload, verified_at, metadata
    ) values (
        v_session.user_id, 'hearts_rewarded', 'admob',
        coalesce(p_ad_unit_id, v_session.ad_unit_id), p_nonce, p_transaction_id,
        'verified', v_amount, 'hearts', v_amount, p_payload, now(),
        jsonb_build_object('source', 'admob_ssv', 'environment', p_environment)
    )
    on conflict (transaction_id) do nothing;

    if not exists (
        select 1 from public.rewarded_ad_events
        where transaction_id = p_transaction_id and claim_token = p_nonce
    ) then
        return jsonb_build_object('ok', true, 'duplicate', true, 'balance', null);
    end if;

    insert into public.heart_wallets (user_id) values (v_session.user_id)
    on conflict (user_id) do nothing;

    select * into v_wallet from public.heart_wallets
    where user_id = v_session.user_id for update;

    v_new_balance := v_wallet.balance + v_amount;

    update public.heart_wallets
    set balance = v_new_balance,
        lifetime_earned = lifetime_earned + v_amount,
        updated_at = now()
    where user_id = v_session.user_id;

    insert into public.heart_transactions (
        user_id, transaction_type, amount, balance_after,
        reference_type, reference_id, idempotency_key, description
    ) values (
        v_session.user_id, 'rewarded_ad_credit', v_amount, v_new_balance,
        'ad_session', v_session.id::text,
        'ssv:' || p_transaction_id,
        format('Rewarded video: +%s Hearts', v_amount)
    )
    on conflict (user_id, idempotency_key) do nothing
    returning id into v_tx_id;

    update public.reward_ad_sessions
    set status = 'verified', verified_at = now()
    where id = v_session.id;

    return jsonb_build_object(
        'ok', true,
        'duplicate', v_tx_id is null,
        'credited', v_amount,
        'balance', v_new_balance
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 6. Wallet (canonical types) + paginated history
-- ---------------------------------------------------------------------------
create or replace function public.get_heart_wallet()
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_wallet public.heart_wallets;
    v_today date := (now() at time zone 'utc')::date;
    v_earned_today integer;
    v_rewards_today integer;
    v_daily_limit integer;
    v_features jsonb;
    v_transactions jsonb;
    v_unlocks jsonb;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    v_wallet := public.ensure_heart_wallet(v_user);

    select coalesce(sum(amount), 0) into v_earned_today
    from public.heart_transactions
    where user_id = v_user
      and transaction_type = 'rewarded_ad_credit'
      and created_at >= v_today::timestamptz;

    select count(*) into v_rewards_today
    from public.heart_transactions
    where user_id = v_user
      and transaction_type = 'rewarded_ad_credit'
      and created_at >= v_today::timestamptz;

    select daily_limit into v_daily_limit
    from public.heart_features where feature_key = 'rewarded_ad';

    select coalesce(jsonb_agg(jsonb_build_object(
        'feature_key', f.feature_key,
        'enabled', f.enabled,
        'heart_cost', f.heart_cost,
        'reward_amount', f.reward_amount,
        'daily_limit', f.daily_limit,
        'description', f.description
    ) order by f.heart_cost), '[]'::jsonb)
    into v_features
    from public.heart_features f;

    select coalesce(jsonb_agg(jsonb_build_object(
        'id', t.id,
        'type', t.transaction_type,
        'amount', t.amount,
        'balance_after', t.balance_after,
        'description', t.description,
        'created_at', t.created_at
    ) order by t.created_at desc), '[]'::jsonb)
    into v_transactions
    from (
        select * from public.heart_transactions
        where user_id = v_user
        order by created_at desc
        limit 50
    ) t;

    select coalesce(jsonb_agg(u.target_user_id), '[]'::jsonb)
    into v_unlocks
    from public.heart_unlocks u
    where u.user_id = v_user;

    return jsonb_build_object(
        'balance', v_wallet.balance,
        'lifetime_earned', v_wallet.lifetime_earned,
        'lifetime_spent', v_wallet.lifetime_spent,
        'earned_today', v_earned_today,
        'rewards_today', v_rewards_today,
        'daily_limit', v_daily_limit,
        'features', v_features,
        'transactions', v_transactions,
        'unlocked_user_ids', v_unlocks
    );
end;
$$;

create or replace function public.get_heart_transaction_history(
    p_limit integer default 20,
    p_before timestamptz default null
)
returns jsonb
language plpgsql
stable
security definer
set search_path = public
as $$
declare
    v_user uuid := auth.uid();
    v_limit integer := least(greatest(coalesce(p_limit, 20), 1), 50);
    v_rows jsonb;
    v_count integer;
    v_has_more boolean;
    v_next timestamptz;
begin
    if v_user is null then raise exception 'unauthorized' using errcode = '42501'; end if;

    with page as (
        select
            t.*,
            row_number() over (order by t.created_at desc) as rn
        from public.heart_transactions t
        where t.user_id = v_user
          and (p_before is null or t.created_at < p_before)
        order by t.created_at desc
        limit v_limit + 1
    )
    select
        coalesce(jsonb_agg(jsonb_build_object(
            'id', t.id,
            'type', t.transaction_type,
            'amount', t.amount,
            'balance_after', t.balance_after,
            'description', t.description,
            'created_at', t.created_at
        ) order by t.created_at desc) filter (where t.rn <= v_limit), '[]'::jsonb),
        count(*),
        (select min(p.created_at) from page p where p.rn = v_limit)
    into v_rows, v_count, v_next
    from page t;

    v_has_more := v_count > v_limit;

    return jsonb_build_object(
        'transactions', v_rows,
        'has_more', v_has_more,
        'next_before', case when v_has_more then v_next else null end
    );
end;
$$;

-- ---------------------------------------------------------------------------
-- 7. Grants
-- ---------------------------------------------------------------------------
revoke all on function public.credit_heart_purchase(uuid, text, text, text, integer, text, jsonb)
    from public, anon, authenticated;
grant execute on function public.credit_heart_purchase(uuid, text, text, text, integer, text, jsonb)
    to service_role;

revoke all on function public.revoke_heart_purchase(text, text)
    from public, anon, authenticated;
grant execute on function public.revoke_heart_purchase(text, text) to service_role;

revoke all on function public.credit_verified_heart_reward(text, text, integer, text, jsonb, text)
    from public, anon, authenticated;
grant execute on function public.credit_verified_heart_reward(text, text, integer, text, jsonb, text)
    to service_role;

-- The 5-argument version from v0.6.0 is superseded; keep it working for the
-- already-deployed edge function by delegating to the new one.
create or replace function public.credit_verified_heart_reward(
    p_nonce text,
    p_transaction_id text,
    p_reward_amount integer,
    p_ad_unit_id text default null,
    p_payload jsonb default '{}'::jsonb
)
returns jsonb
language sql
security definer
set search_path = public
as $$
    select public.credit_verified_heart_reward(
        p_nonce, p_transaction_id, p_reward_amount, p_ad_unit_id, p_payload, 'production'
    );
$$;
revoke all on function public.credit_verified_heart_reward(text, text, integer, text, jsonb)
    from public, anon, authenticated;
grant execute on function public.credit_verified_heart_reward(text, text, integer, text, jsonb)
    to service_role;

revoke all on function public.get_daily_reward_status() from public, anon;
revoke all on function public.claim_daily_signup_reward() from public, anon;
revoke all on function public.get_heart_store_products() from public, anon;
revoke all on function public.get_heart_transaction_history(integer, timestamptz) from public, anon;
revoke all on function public.create_rewarded_ad_session(text) from public, anon;

grant execute on function public.get_daily_reward_status() to authenticated;
grant execute on function public.claim_daily_signup_reward() to authenticated;
grant execute on function public.get_heart_store_products() to authenticated;
grant execute on function public.get_heart_transaction_history(integer, timestamptz) to authenticated;
grant execute on function public.create_rewarded_ad_session(text) to authenticated;
grant execute on function public.begin_heart_ad_session(text) to authenticated;
grant execute on function public.get_heart_wallet() to authenticated;
grant execute on function public.get_ad_reward_status(text) to authenticated;

-- Configuration the app reads instead of hardcoding.
insert into public.application_configuration (key, value, description)
values
    ('admob_environment', '"production"'::jsonb, 'production or development; dev SSV only credits heart_dev_testers'),
    ('heart_welcome_total', '170'::jsonb, 'Total Hearts in the one-time 7-day welcome track')
on conflict (key) do nothing;
