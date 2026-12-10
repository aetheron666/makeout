-- ===========================================================================
-- MakeOut :: 0006 : remote configuration, quotas and feature flags
-- Values here are readable by clients but only writable by service role /
-- the dashboard. Quotas and reward values live here so they can change
-- without shipping an app update.
-- ===========================================================================

insert into public.application_configuration (key, value, description) values
    ('like_daily_limit', '50'::jsonb, 'Free likes per user per UTC day'),
    ('intro_daily_limit', '3'::jsonb, 'Free direct intros per day'),
    ('likes_free_preview', '6'::jsonb, 'Likers revealed without premium or ads'),
    ('views_free_preview', '4'::jsonb, 'Profile visitors revealed without premium or ads'),
    ('swipe_rate_per_minute', '120'::jsonb, 'Hard anti-spam swipe ceiling'),
    ('message_rate_per_10s', '20'::jsonb, 'Message anti-spam ceiling'),
    ('reports_per_day', '20'::jsonb, 'Report submissions per user per day'),
    ('rewarded_ads_per_day', '20'::jsonb, 'Rewarded ad views per user per day'),
    ('reward_likes_rewarded_units', '3'::jsonb, 'Likes granted per verified rewarded ad'),
    ('reward_views_rewarded_units', '3'::jsonb, 'Visitors granted per verified rewarded ad'),
    ('reward_extra_likes_units', '5'::jsonb, 'Likes granted by an extra-likes reward'),
    ('reward_boost_rewarded_units', '1'::jsonb, 'Boost grants per rewarded ad'),
    ('native_ad_frequency', '6'::jsonb, 'Show a sponsored card every N discovery profiles'),
    ('min_app_version', '"1.0.0"'::jsonb, 'Below this version the client shows a hard update prompt')
on conflict (key) do update set value = excluded.value, description = excluded.description;

insert into public.feature_flags (key, enabled, rollout_pct, description) values
    ('rewarded_ads', true, 100, 'Rewarded video placements'),
    ('native_discovery_ads', true, 100, 'Sponsored cards inside the discovery deck'),
    ('profile_verification', false, 0, 'Selfie verification flow (not yet launched)'),
    ('nearby_discovery', true, 100, 'Distance-filtered discovery'),
    ('profile_view_history', true, 100, 'Who viewed you'),
    ('direct_intros', true, 50, 'Free daily introductions before matching')
on conflict (key) do update set enabled = excluded.enabled, rollout_pct = excluded.rollout_pct;

-- Everyone starts with default notification preferences.
create or replace function public.ensure_user_defaults()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    insert into public.profile_preferences (user_id) values (new.id)
    on conflict (user_id) do nothing;
    insert into public.notification_preferences (user_id) values (new.id)
    on conflict (user_id) do nothing;
    insert into public.user_verification_status (user_id) values (new.id)
    on conflict (user_id) do nothing;
    return new;
end;
$$;

drop trigger if exists profiles_defaults on public.profiles;
create trigger profiles_defaults after insert on public.profiles
for each row execute function public.ensure_user_defaults();
